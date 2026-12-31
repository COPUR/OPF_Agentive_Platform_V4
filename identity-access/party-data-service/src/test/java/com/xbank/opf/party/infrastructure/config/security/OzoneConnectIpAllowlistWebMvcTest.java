package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.EvaluateOzoneConnectNetworkPolicyUseCase;
import com.xbank.opf.party.application.service.AispDataService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.OzoneConnectNetworkPolicyService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.infrastructure.adapter.in.web.AispDataSharingController;
import com.xbank.opf.party.infrastructure.adapter.in.web.KubernetesHealthProbesController;
import com.xbank.opf.party.infrastructure.adapter.in.web.OzoneConnectSecurityValidationController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryOzoneConnectAllowlistAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryOzoneConnectSecurityValidationStoreAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.yaml.snakeyaml.Yaml;

/**
 * OPF-141 WebMvc HTTP filter-chain and declarative IaC gate tests verifying Ozone Connect
 * mandatory IP allowlisting, X-Forwarded-For spoofing rejection, direct-origin blocking,
 * API Hub identity pinning, and pen-test Security Validation endpoints.
 */
@WebMvcTest(controllers = {
        AispDataSharingController.class,
        OzoneConnectSecurityValidationController.class,
        KubernetesHealthProbesController.class
})
@Import({
        ApiSecurityConfig.class,
        OzoneConnectIpAllowlistFilter.class,
        OzoneConnectIpAllowlistWebMvcTest.TestBeans.class
})
@TestPropertySource(properties = {
        "management.endpoint.health.probes.enabled=true",
        "opf.ozone-connect.enabled=true",
        "opf.ozone-connect.environment=PRE_PRODUCTION",
        "opf.ozone-connect.allowed-egress-ips[0]=20.233.146.165",
        "opf.ozone-connect.temporary-tester-ips[0]=198.51.100.250",
        "opf.ozone-connect.require-edge-gateway-isolation=true",
        "opf.ozone-connect.require-api-hub-pinning=true",
        "opf.ozone-connect.pinned-api-hub-subjects[0]=CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE",
        "opf.ozone-connect.pinned-api-hub-jwt-subjects[0]=nebras-api-hub-c4",
        "opf.security.require-mtls-header-binding=true"
})
class OzoneConnectIpAllowlistWebMvcTest {

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String C4_SUBJECT = "CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE";
    private static final String KONG_SPIFFE = "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway";

    @TestConfiguration
    static class TestBeans {
        @Bean
        InMemoryConsentRepository consentRepository() {
            return new InMemoryConsentRepository();
        }

        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repo) {
            return new ConsentManagementService(repo, 30);
        }

        @Bean
        InMemoryAispDataAdapter aispDataAdapter() {
            return new InMemoryAispDataAdapter();
        }

        @Bean
        AispDataService aispDataService(ConsentManagementService consentService, InMemoryAispDataAdapter adapter) {
            return new AispDataService(consentService, adapter, 50);
        }

        @Bean
        InMemoryOzoneConnectAllowlistAuditAdapter ozoneAuditAdapter() {
            return new InMemoryOzoneConnectAllowlistAuditAdapter();
        }

        @Bean
        InMemoryOzoneConnectSecurityValidationStoreAdapter ozoneReportStore() {
            return new InMemoryOzoneConnectSecurityValidationStoreAdapter();
        }

        @Bean
        EvaluateOzoneConnectNetworkPolicyUseCase evaluateOzoneConnectNetworkPolicyUseCase(
                PartyModuleProperties properties,
                InMemoryOzoneConnectAllowlistAuditAdapter auditAdapter,
                InMemoryOzoneConnectSecurityValidationStoreAdapter storeAdapter
        ) {
            return new PartyCapacityConfig().evaluateOzoneConnectNetworkPolicyUseCase(
                    properties, auditAdapter, storeAdapter
            );
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentManagementService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void enforcesRealSourceIpAllowlistIgnoresSpoofedForwardedHeadersAndBlocksDirectOriginAtHttpEdge() throws Exception {
        byte[] certBytes = "nebras-c4-apihub-client-cert".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(certBytes);
        String hexHash = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(certBytes)
        );
        String xfcc = "By=spiffe://cluster.local/ns/opf-sandbox/sa/party-data-service;Hash=" + hexHash
                + ";Subject=\"" + C4_SUBJECT + "\";URI=" + KONG_SPIFFE;

        Consent consent = consentManagementService.createConsent("accounts balances", Duration.ofMinutes(15));
        consentManagementService.authorizeConsent(consent.consentId());

        // 1. Pre-production API Hub egress IP 20.233.146.165 + verified Kong edge XFCC + C4 cert + FAPI JWT -> 200 OK
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .with(req -> {
                            req.setRemoteAddr("20.233.146.165");
                            return req;
                        })
                        .header(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER, xfcc)
                        .header("X-Consent-ID", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "fapi-opf141-edge-ok")
                        .with(aispTppJwt(thumbprint, "nebras-api-hub-c4")))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Ozone-Allowlist-Audit-Hash"))
                .andExpect(jsonPath("$.Data.Account").isArray());

        // 2. Non-allowlisted remoteAddr with X-Forwarded-For spoofing 20.233.146.165 + valid cert -> 403 Forbidden
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.77");
                            return req;
                        })
                        .header("X-Forwarded-For", "20.233.146.165")
                        .header("X-Real-IP", "20.233.146.165")
                        .header(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER, xfcc)
                        .header("X-Consent-ID", consent.consentId())
                        .with(aispTppJwt(thumbprint, "nebras-api-hub-c4")))
                .andExpect(status().isForbidden())
                .andExpect(header().exists("X-Ozone-Allowlist-Audit-Hash"))
                .andExpect(jsonPath("$.code").value("SOURCE_IP_SPOOFING_ATTEMPT_BLOCKED"));

        // 3. Direct-to-origin bypass (no edge gateway attestation / untrusted SPIFFE) -> 403 DIRECT_ORIGIN_ACCESS_BLOCKED
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .with(req -> {
                            req.setRemoteAddr("20.233.146.165");
                            return req;
                        })
                        .header("X-Consent-ID", consent.consentId())
                        .with(aispTppJwt(thumbprint, "nebras-api-hub-c4")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DIRECT_ORIGIN_ACCESS_BLOCKED"));

        // 4. Connectivity-check endpoint from temporary tester IP without mTLS cert -> 403 CONNECTIVITY_CHECK_MTLS_REQUIRED
        mockMvc.perform(get("/ozone-connect/v1/connectivity-check")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.250");
                            return req;
                        })
                        .header("X-Edge-Gateway-Verified", KONG_SPIFFE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONNECTIVITY_CHECK_MTLS_REQUIRED"));

        // 4b. Connectivity-check endpoint from API Hub egress IP WITH verified edge + C4 mTLS -> 200 OK
        mockMvc.perform(get("/ozone-connect/v1/connectivity-check")
                        .with(req -> {
                            req.setRemoteAddr("20.233.146.165");
                            return req;
                        })
                        .header(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER, xfcc)
                        .with(aispTppJwt(thumbprint, "nebras-api-hub-c4")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONNECTED"))
                .andExpect(jsonPath("$.mtlsEnforced").value(true));

        // 4c. Unknown path under Ozone Connect Base URL from API Hub egress IP -> 404 UNKNOWN_OZONE_CONNECT_PATH_REJECTED
        mockMvc.perform(get("/ozone-connect/v1/unknown-debug-endpoint")
                        .with(req -> {
                            req.setRemoteAddr("20.233.146.165");
                            return req;
                        })
                        .header(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER, xfcc)
                        .with(aispTppJwt(thumbprint, "nebras-api-hub-c4")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("UNKNOWN_OZONE_CONNECT_PATH_REJECTED"));

        // 5. Internal actuator probe remains unaffected by Ozone Connect external route filter
        mockMvc.perform(get("/actuator/health")
                        .with(req -> {
                            req.setRemoteAddr("10.0.1.15");
                            return req;
                        }))
                .andExpect(status().isOk());
    }

    @Test
    void exposesInternalRbacProtectedPenTestSecurityValidationAndAuditEndpoints() throws Exception {
        byte[] opCert = "internal-operator-mtls-cert".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(opCert);

        String body = """
                {
                  "nonAllowlistedSourceIp": "203.0.113.42",
                  "temporarilyAllowlistedTesterIp": "198.51.100.250",
                  "apiHubCertSubject": "CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE",
                  "trustFrameworkCertSubject": "CN=tpp.participant.trustframework.ae,O=Regulated TPP,C=AE"
                }
                """;

        // 1. Unauthenticated call rejected with 401
        mockMvc.perform(post("/internal/sca/ozone-connect/security-validation")
                        .header("Idempotency-Key", "idem-http-141-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        // 2. TPP caller rejected on internal pen-test endpoint with 403 (RBAC separation)
        mockMvc.perform(post("/internal/sca/ozone-connect/security-validation")
                        .header("Idempotency-Key", "idem-http-141-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(aispTppJwt(thumbprint, "tpp-caller")))
                .andExpect(status().isForbidden());

        // 3. INTERNAL_OPERATOR executes tests 1-4 -> 201 Created, allTestsPassed=true
        mockMvc.perform(post("/internal/sca/ozone-connect/security-validation")
                        .header("Idempotency-Key", "idem-http-141-1")
                        .header("X-FAPI-Interaction-ID", "fapi-secval-http-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.allTestsPassed").value(true))
                .andExpect(jsonPath("$.results.length()").value(4));

        // 4. Replaying with same Idempotency-Key -> 200 OK, idempotentReplay=true
        mockMvc.perform(post("/internal/sca/ozone-connect/security-validation")
                        .header("Idempotency-Key", "idem-http-141-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 5. Audit trail endpoint returns verified SHA-256 chain
        mockMvc.perform(get("/internal/sca/ozone-connect/audit-trail")
                        .queryParam("limit", "20")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.entries").isArray());

        // 6. Conflicting payload on same Idempotency-Key returns 409 IDEMPOTENCY_KEY_PAYLOAD_CONFLICT
        mockMvc.perform(post("/internal/sca/ozone-connect/security-validation")
                        .header("Idempotency-Key", "idem-http-141-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nonAllowlistedSourceIp\":\"203.0.113.99\"}")
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_PAYLOAD_CONFLICT"));

        // 7. Missing Idempotency-Key returns 400 MISSING_IDEMPOTENCY_KEY
        mockMvc.perform(post("/internal/sca/ozone-connect/security-validation")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(internalOperatorJwt(thumbprint)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_IDEMPOTENCY_KEY"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void verifiesKongIstioAndNetworkPolicyDeclarativeOzoneConnectEgressAllowlistAndOriginIsolation() throws Exception {
        Path repoRoot = locateRepoRoot();
        Yaml yaml = new Yaml();

        // 1. Kong ip-restriction on opf-party-data-service with published Nebras egress IPs
        Map<String, Object> kongDoc = yaml.load(
                Files.readString(repoRoot.resolve("infrastructure/sandbox/kong/kong.yml"), StandardCharsets.UTF_8)
        );
        List<Map<String, Object>> services = (List<Map<String, Object>>) kongDoc.get("services");
        Map<String, Object> partySvc = services.stream()
                .filter(s -> "opf-party-data-service".equals(s.get("name")))
                .findFirst()
                .orElseThrow();
        List<Map<String, Object>> plugins = (List<Map<String, Object>>) partySvc.get("plugins");
        Map<String, Object> ipPlugin = plugins.stream()
                .filter(p -> "ip-restriction".equals(p.get("name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Kong ip-restriction plugin on opf-party-data-service"));
        Map<String, Object> ipCfg = (Map<String, Object>) ipPlugin.get("config");
        List<String> allowedCidrs = (List<String>) ipCfg.get("allow");
        assertThat(allowedCidrs).contains("20.233.146.165/32", "20.233.220.125/32");

        // 2. Istio ingress AuthorizationPolicy enforces remoteIpBlocks (real peer IP, never X-Forwarded-For)
        String meshPolicyRaw = Files.readString(
                repoRoot.resolve("infrastructure/openshift/05-mtls-mesh-policy.yaml"), StandardCharsets.UTF_8
        );
        assertThat(meshPolicyRaw)
                .contains("opf-ozone-connect-api-hub-ip-allowlist")
                .contains("remoteIpBlocks")
                .contains("20.233.146.165/32")
                .contains("20.233.220.125/32");

        // 3. OpenShift NetworkPolicy keeps party-data-service unreachable directly from external ingress
        String netpolRaw = Files.readString(
                repoRoot.resolve("infrastructure/openshift/06-pdb-hpa-netpol.yaml"), StandardCharsets.UTF_8
        );
        assertThat(netpolRaw).contains("name: party-data-service-netpol");
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor aispTppJwt(
            String thumbprint,
            String subject
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer(ISSUER)
                        .subject(subject)
                        .audience(List.of("opf-open-finance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "nebras-api-hub-c4")
                        .claim("opf_identity_type", "TPP")
                        .claim("scope", "openfinance:accounts.read")
                        .claim("cnf", Map.of("x5t#S256", thumbprint)))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                        new SimpleGrantedAuthority("IDENTITY_TPP"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor internalOperatorJwt(
            String thumbprint
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer(ISSUER)
                        .subject("secval-operator-01")
                        .audience(List.of("opf-internal-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "opf-secval-runner")
                        .claim("opf_identity_type", "INTERNAL_OPERATOR")
                        .claim("scope", "internal:consent.manage")
                        .claim("cnf", Map.of("x5t#S256", thumbprint)))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_internal:consent.manage"),
                        new SimpleGrantedAuthority("IDENTITY_INTERNAL_OPERATOR"));
    }

    private static Path locateRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.exists(current.resolve("pom.xml")) && Files.exists(current.resolve("infrastructure"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Unable to locate OPF_Agentive_Platform_V4 repository root");
    }
}
