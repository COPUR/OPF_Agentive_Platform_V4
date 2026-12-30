package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ProvisionTppUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.yaml.snakeyaml.Yaml;

/**
 * Executable CI compliance gate modelling CBUAE Open Finance (CAAP) and FAPI 2.0
 * Security Profile controls across HTTP resource-server runtime, cryptography,
 * Kong API Gateway declarative policies, Istio service-mesh mTLS manifests,
 * and the OpenAPI 3.1 contract.
 */
@WebMvcTest(controllers = {ConsentController.class, TppProvisioningController.class})
@Import(ApiSecurityConfig.class)
@TestPropertySource(properties = {
        "opf.security.require-mtls-header-binding=true"
})
class CaapFapi2ExecutableComplianceCiTest {
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ManageConsentUseCase manageConsentUseCase;

    @MockitoBean
    private ProvisionTppUseCase provisionTppUseCase;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void caapFapi2Control01_enforcesRfc8705MtlsCertificateBoundTokensAtHttpBoundary() throws Exception {
        byte[] syntheticCert = "caap-fapi2-tpp-client-cert".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(syntheticCert);
        String wrongThumbprint = MtlsCertificateBindingValidator.computeX5tS256("stolen-token-caller".getBytes(StandardCharsets.UTF_8));
        String hexSha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(syntheticCert));

        given(manageConsentUseCase.createConsent(isNull(), isNull()))
                .willReturn(Consent.create(
                        "c-22222222-2222-4222-8222-222222222222",
                        ConsentScope.parseRequired("accounts balances"),
                        FIXED_NOW,
                        Duration.ofMinutes(15)
                ));

        // 1. Missing mTLS client certificate header must fail closed (403)
        mockMvc.perform(post("/internal/sca/consent")
                        .with(jwt().jwt(token -> internalConsentJwt(token, thumbprint)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // 2. Stolen token with mismatched Kong mTLS thumbprint must fail closed (403)
        mockMvc.perform(post("/internal/sca/consent")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, wrongThumbprint)
                        .with(jwt().jwt(token -> internalConsentJwt(token, thumbprint)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // 3. Istio XFCC from untrusted SPIFFE workload must fail closed (403)
        mockMvc.perform(post("/internal/sca/consent")
                        .header(
                                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "Hash=" + hexSha256 + ";URI=spiffe://cluster.local/ns/default/sa/untrusted"
                        )
                        .with(jwt().jwt(token -> internalConsentJwt(token, thumbprint)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // 4. Matching Kong X-Client-Cert-Thumbprint succeeds (201)
        mockMvc.perform(post("/internal/sca/consent")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(jwt().jwt(token -> internalConsentJwt(token, thumbprint)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());

        // 5. Matching Istio XFCC hex SHA-256 + trusted SPIFFE principal succeeds (201)
        mockMvc.perform(post("/internal/sca/consent")
                        .header(
                                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "By=spiffe://cluster.local/ns/opf-sandbox/sa/party-data-service;"
                                        + "Hash=" + hexSha256 + ";"
                                        + "URI=spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"
                        )
                        .with(jwt().jwt(token -> internalConsentJwt(token, thumbprint)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());
    }

    @Test
    void caapFapi2Control02_enforcesRfc9449DpopProofBindingAndReplayProtection() throws Exception {
        ECKey ecKey = new ECKeyGenerator(Curve.P_256).keyID("caap-dpop-ec-1").generate();
        String expectedJkt = ecKey.toPublicJWK().computeThumbprint().toString();
        String accessToken = "eyJhbGciOiJFUzI1NiJ9.caap-fapi2-payload.sig";
        String ath = DpopProofValidator.computeAccessTokenHash(accessToken);
        String targetUri = "https://api.opf.xbank.internal/open-banking/v3.1/aisp/accounts";

        SignedJWT dpopJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256)
                        .type(new JOSEObjectType("dpop+jwt"))
                        .jwk(ecKey.toPublicJWK())
                        .build(),
                new JWTClaimsSet.Builder()
                        .jwtID("caap-jti-001")
                        .claim("htm", "GET")
                        .claim("htu", targetUri)
                        .issueTime(Date.from(FIXED_NOW))
                        .claim("ath", ath)
                        .build()
        );
        dpopJwt.sign(new ECDSASigner(ecKey));
        String compactProof = dpopJwt.serialize();

        DpopProofValidator dpopValidator = new DpopProofValidator(
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC),
                Duration.ofSeconds(60),
                Duration.ofSeconds(5)
        );

        DpopProofValidator.DpopValidationResult result =
                dpopValidator.validate(compactProof, "GET", targetUri, "DPoP " + accessToken, expectedJkt);
        assertThat(result.jkt()).isEqualTo(expectedJkt);
        assertThat(result.htm()).isEqualTo("GET");

        // Replay of the exact same jti must be blocked
        assertThatThrownBy(() -> dpopValidator.validate(compactProof, "GET", targetUri, "DPoP " + accessToken, expectedJkt))
                .isInstanceOf(DpopProofValidator.DpopValidationException.class)
                .extracting(ex -> ((DpopProofValidator.DpopValidationException) ex).getErrorCode())
                .isEqualTo("DPOP_REPLAY_DETECTED");
    }

    @Test
    void caapFapi2Control03_enforcesPkceS256JarmSignatureAndA256GcmJwe() {
        Fapi2JarmAndJweService cryptoService = new Fapi2JarmAndJweService();

        String verifier = "v".repeat(64);
        String challenge = cryptoService.computePkceS256Challenge(verifier);
        assertThat(cryptoService.verifyPkceS256(verifier, challenge)).isTrue();
        assertThat(cryptoService.verifyPkceS256("x".repeat(64), challenge)).isFalse();

        KeyPair jarmKeys = cryptoService.generateEphemeralRsaKeyPair();
        String jarmToken = cryptoService.signJarmResponse(
                new Fapi2JarmAndJweService.JarmClaims(
                        ISSUER, "tpp-cbuae-01", "state-123", "auth-code-xyz", FIXED_NOW.plusSeconds(120).getEpochSecond()
                ),
                jarmKeys.getPrivate()
        );
        assertThat(cryptoService.verifyJarmResponse(jarmToken, jarmKeys.getPublic(), "tpp-cbuae-01", FIXED_NOW)).isTrue();
        assertThat(cryptoService.verifyJarmResponse(jarmToken, jarmKeys.getPublic(), "other-tpp", FIXED_NOW)).isFalse();

        SecretKey jweKey = cryptoService.generateA256GcmKey();
        String payload = "{\"consentId\":\"c-2222\",\"fapiProfile\":\"FAPI-2.0-CAAP\"}";
        String compactJwe = cryptoService.encryptJwePayload(payload, jweKey);
        assertThat(cryptoService.decryptJwePayload(compactJwe, jweKey)).isEqualTo(payload);
    }

    @Test
    void caapFapi2Control04_enforcesIdentitySeparationAndUnauthenticatedFailClosed() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256("tpp-cert".getBytes(StandardCharsets.UTF_8));

        // Unauthenticated call fails with 401
        mockMvc.perform(post("/internal/sca/consent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        // TPP identity cannot call internal SCA consent API even with valid mTLS thumbprint (403)
        mockMvc.perform(post("/internal/sca/consent")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(jwt().jwt(token -> token
                                .issuer(ISSUER)
                                .subject("tpp-client-99")
                                .audience(List.of("opf-open-finance-api"))
                                .expiresAt(Instant.now().plus(Duration.ofMinutes(10)))
                                .claim("scope", "openfinance:accounts.read")
                                .claim("opf_identity_type", "TPP")
                                .claim("client_id", "tpp-client-99")
                                .claim("cnf", Map.of("x5t#S256", thumbprint))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @SuppressWarnings("unchecked")
    void caapInfraGate01_verifiesKongGatewayDeclarativeMtlsAndHttpsPolicy() throws Exception {
        Path kongPath = locateRepoRoot().resolve("infrastructure/sandbox/kong/kong.yml");
        assertThat(kongPath).exists();

        Map<String, Object> kongConfig = new Yaml().load(Files.readString(kongPath, StandardCharsets.UTF_8));
        List<Map<String, Object>> services = (List<Map<String, Object>>) kongConfig.get("services");
        assertThat(services).isNotNull().hasSizeGreaterThanOrEqualTo(2);

        Map<String, Object> openFinanceService = services.stream()
                .filter(svc -> "opf-party-data-service".equals(svc.get("name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing opf-party-data-service in kong.yml"));

        List<Map<String, Object>> routes = (List<Map<String, Object>>) openFinanceService.get("routes");
        assertThat(routes).isNotEmpty();
        for (Map<String, Object> route : routes) {
            List<String> protocols = (List<String>) route.get("protocols");
            assertThat(protocols).as("Route %s must enforce HTTPS only", route.get("name"))
                    .containsExactly("https");
            assertThat(route.get("https_redirect_status_code")).isEqualTo(426);
        }

        // Verify every declared Kong service enforces mtls-auth with strict revocation and full chain validation
        for (Map<String, Object> service : services) {
            List<Map<String, Object>> plugins = (List<Map<String, Object>>) service.get("plugins");
            Map<String, Object> mtlsPlugin = plugins.stream()
                    .filter(plugin -> "mtls-auth".equals(plugin.get("name")))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing mtls-auth plugin on Kong service " + service.get("name")));

            Map<String, Object> mtlsConfig = (Map<String, Object>) mtlsPlugin.get("config");
            assertThat((List<String>) mtlsConfig.get("ca_certificates")).isNotEmpty();
            assertThat(mtlsConfig.get("revocation_check_mode")).isEqualTo("STRICT");
            assertThat(mtlsConfig.get("allow_partial_chain")).isEqualTo(Boolean.FALSE);
            assertThat(mtlsConfig.get("skip_consumer_lookup")).isEqualTo(Boolean.FALSE);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void caapInfraGate02_verifiesIstioServiceMeshStrictMtlsAndZeroTrustPolicies() throws Exception {
        Path repoRoot = locateRepoRoot();
        Yaml yaml = new Yaml();

        // 1. Namespace sidecar injection enabled
        Path namespacePath = repoRoot.resolve("infrastructure/openshift/01-namespace-mesh.yaml");
        Map<String, Object> nsDoc = yaml.load(Files.readString(namespacePath, StandardCharsets.UTF_8));
        Map<String, Object> nsMeta = (Map<String, Object>) nsDoc.get("metadata");
        Map<String, Object> nsLabels = (Map<String, Object>) nsMeta.get("labels");
        assertThat(nsLabels.get("istio-injection")).isEqualTo("enabled");

        // 2. Gateway enforces MUTUAL TLS on 443 with TLS 1.2+ and HTTPS redirect on 80
        Path routingPath = repoRoot.resolve("infrastructure/openshift/04-istio-routing.yaml");
        List<Map<String, Object>> routingDocs = loadAllYamlDocs(routingPath);
        Map<String, Object> gateway = findByKind(routingDocs, "Gateway");
        Map<String, Object> gatewaySpec = (Map<String, Object>) gateway.get("spec");
        List<Map<String, Object>> servers = (List<Map<String, Object>>) gatewaySpec.get("servers");
        boolean hasMutualTls443 = false;
        boolean hasHttpsRedirect80 = false;
        for (Map<String, Object> server : servers) {
            Map<String, Object> port = (Map<String, Object>) server.get("port");
            Map<String, Object> tls = (Map<String, Object>) server.get("tls");
            if (Integer.valueOf(443).equals(port.get("number")) && tls != null) {
                assertThat(tls.get("mode")).isEqualTo("MUTUAL");
                assertThat(tls.get("minProtocolVersion")).isEqualTo("TLSV1_2");
                hasMutualTls443 = true;
            }
            if (Integer.valueOf(80).equals(port.get("number")) && tls != null) {
                assertThat(tls.get("httpsRedirect")).isEqualTo(Boolean.TRUE);
                hasHttpsRedirect80 = true;
            }
        }
        assertThat(hasMutualTls443).as("Istio Gateway must enforce port 443 MUTUAL TLS").isTrue();
        assertThat(hasHttpsRedirect80).as("Istio Gateway must redirect port 80 to HTTPS").isTrue();

        // 3. Mesh-wide PeerAuthentication STRICT + DestinationRule ISTIO_MUTUAL + AuthorizationPolicy
        Path meshPolicyPath = repoRoot.resolve("infrastructure/openshift/05-mtls-mesh-policy.yaml");
        assertThat(meshPolicyPath).exists();
        List<Map<String, Object>> policyDocs = loadAllYamlDocs(meshPolicyPath);

        Map<String, Object> peerAuth = findByKind(policyDocs, "PeerAuthentication");
        Map<String, Object> peerSpec = (Map<String, Object>) peerAuth.get("spec");
        Map<String, Object> peerMtls = (Map<String, Object>) peerSpec.get("mtls");
        assertThat(peerMtls.get("mode")).isEqualTo("STRICT");

        Map<String, Object> destRule = findByKind(policyDocs, "DestinationRule");
        Map<String, Object> destSpec = (Map<String, Object>) destRule.get("spec");
        Map<String, Object> trafficPolicy = (Map<String, Object>) destSpec.get("trafficPolicy");
        Map<String, Object> destTls = (Map<String, Object>) trafficPolicy.get("tls");
        assertThat(destTls.get("mode")).isEqualTo("ISTIO_MUTUAL");

        Map<String, Object> authzPolicy = findByKind(policyDocs, "AuthorizationPolicy");
        Map<String, Object> authzSpec = (Map<String, Object>) authzPolicy.get("spec");
        assertThat(authzSpec.get("action")).isEqualTo("ALLOW");
        List<Map<String, Object>> rules = (List<Map<String, Object>>) authzSpec.get("rules");
        assertThat(rules).isNotEmpty();
        List<Map<String, Object>> fromList = (List<Map<String, Object>>) rules.get(0).get("from");
        Map<String, Object> source = (Map<String, Object>) fromList.get(0).get("source");
        List<String> principals = (List<String>) source.get("principals");
        assertThat(principals).contains("cluster.local/ns/opf-sandbox/sa/kong-gateway");
    }

    @Test
    @SuppressWarnings("unchecked")
    void caapContractGate03_verifiesOpenApiMutualTlsSecuritySchemeDeclaration() throws Exception {
        Path openApiPath = locateRepoRoot().resolve(
                "docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml"
        );
        assertThat(openApiPath).exists();

        Map<String, Object> contract = new Yaml().load(Files.readString(openApiPath, StandardCharsets.UTF_8));
        Map<String, Object> components = (Map<String, Object>) contract.get("components");
        Map<String, Object> securitySchemes = (Map<String, Object>) components.get("securitySchemes");

        assertThat(securitySchemes).containsKeys("MTLS", "OpenFinanceBearerAuth", "InternalBearerAuth");
        Map<String, Object> mtlsScheme = (Map<String, Object>) securitySchemes.get("MTLS");
        assertThat(mtlsScheme.get("type")).isEqualTo("mutualTLS");
    }

    @Test
    @SuppressWarnings("unchecked")
    void caapInfraGate04_verifiesCrossGatewayAndMeshIdentitySeparationPolicies() throws Exception {
        Path repoRoot = locateRepoRoot();

        // 1. Kong API Gateway enforces route-level ACL consumer group separation across all 4 services and 5 identity families
        Map<String, Object> kongConfig = new Yaml().load(
                Files.readString(repoRoot.resolve("infrastructure/sandbox/kong/kong.yml"), StandardCharsets.UTF_8)
        );
        List<Map<String, Object>> services = (List<Map<String, Object>>) kongConfig.get("services");
        List<String> serviceNames = services.stream().map(svc -> (String) svc.get("name")).toList();
        assertThat(serviceNames).contains(
                "ai-cognitive-layer",
                "opf-party-data-service",
                "opf-anti-corruption-layer",
                "opf-ai-patterns-fte"
        );

        java.util.Set<String> allConsumerGroups = new java.util.LinkedHashSet<>();
        for (Map<String, Object> svc : services) {
            String svcName = (String) svc.get("name");
            List<Map<String, Object>> routes = (List<Map<String, Object>>) svc.get("routes");
            assertThat(routes).as("Service %s must define routes", svcName).isNotEmpty();
            for (Map<String, Object> route : routes) {
                assertThat((List<String>) route.get("protocols")).containsExactly("https");
                assertThat(route.get("https_redirect_status_code")).isEqualTo(426);
                List<Map<String, Object>> routePlugins = (List<Map<String, Object>>) route.get("plugins");
                Map<String, Object> aclPlugin = routePlugins.stream()
                        .filter(p -> "acl".equals(p.get("name")))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing route acl plugin on " + route.get("name")));
                Map<String, Object> aclConfig = (Map<String, Object>) aclPlugin.get("config");
                List<String> allowGroups = (List<String>) aclConfig.get("allow");
                assertThat(allowGroups).isNotEmpty();
                allConsumerGroups.addAll(allowGroups);

                if ("opf-anti-corruption-layer".equals(svcName)) {
                    assertThat(allowGroups).doesNotContain("tpp-consumers", "customer-consumers");
                }
                if ("agent-fte-hitl-approve-route".equals(route.get("name"))) {
                    assertThat(allowGroups).containsExactly("internal-operator-consumers");
                }
            }
        }
        assertThat(allConsumerGroups).contains(
                "tpp-consumers",
                "lfi-consumers",
                "customer-consumers",
                "internal-operator-consumers",
                "agent-fte-consumers"
        );

        // 2. Istio service mesh enforces RequestAuthentication + per-service AuthorizationPolicy across all 5 services & 5 identity families
        List<Map<String, Object>> meshDocs = loadAllYamlDocs(
                repoRoot.resolve("infrastructure/openshift/05-mtls-mesh-policy.yaml")
        );
        Map<String, Object> requestAuth = findByKind(meshDocs, "RequestAuthentication");
        assertThat(requestAuth).isNotNull();

        List<Map<String, Object>> authzPolicies = meshDocs.stream()
                .filter(doc -> "AuthorizationPolicy".equals(doc.get("kind")))
                .toList();
        List<String> targetedApps = authzPolicies.stream()
                .map(doc -> (Map<String, Object>) doc.get("spec"))
                .map(spec -> (Map<String, Object>) spec.get("selector"))
                .map(sel -> (Map<String, Object>) sel.get("matchLabels"))
                .map(labels -> (String) labels.get("app"))
                .toList();
        assertThat(targetedApps).contains(
                "party-data-service",
                "cognitive-layer",
                "anti-corruption-layer",
                "ai-patterns",
                "mediator-layer"
        );

        java.util.Set<String> allMeshIdentityClaims = new java.util.LinkedHashSet<>();
        for (Map<String, Object> policy : authzPolicies) {
            Map<String, Object> spec = (Map<String, Object>) policy.get("spec");
            Map<String, Object> selector = (Map<String, Object>) spec.get("selector");
            String app = (String) ((Map<String, Object>) selector.get("matchLabels")).get("app");
            List<Map<String, Object>> rules = (List<Map<String, Object>>) spec.get("rules");
            for (Map<String, Object> rule : rules) {
                List<Map<String, Object>> when = (List<Map<String, Object>>) rule.get("when");
                assertThat(when).as("Policy for %s must enforce identity-type claim condition", app).isNotEmpty();
                for (Map<String, Object> cond : when) {
                    if ("request.auth.claims[opf_identity_type]".equals(cond.get("key"))) {
                        List<String> values = (List<String>) cond.get("values");
                        allMeshIdentityClaims.addAll(values);
                        if ("anti-corruption-layer".equals(app)) {
                            assertThat(values).doesNotContain("TPP", "CUSTOMER");
                        }
                    }
                }
            }
        }
        assertThat(allMeshIdentityClaims).containsExactlyInAnyOrder(
                "TPP", "LFI", "CUSTOMER", "INTERNAL_OPERATOR", "AGENT_FTE"
        );
    }

    private org.springframework.security.oauth2.jwt.Jwt.Builder internalConsentJwt(
            org.springframework.security.oauth2.jwt.Jwt.Builder token,
            String thumbprint
    ) {
        return token
                .issuer(ISSUER)
                .subject("operator-caap-01")
                .audience(List.of("opf-internal-api"))
                .expiresAt(Instant.now().plus(Duration.ofMinutes(10)))
                .claim("scope", "internal:consent.manage")
                .claim("opf_identity_type", "INTERNAL_OPERATOR")
                .claim("client_id", "kong-mtls-client")
                .claim("cnf", Map.of("x5t#S256", thumbprint));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> loadAllYamlDocs(Path path) throws Exception {
        List<Map<String, Object>> docs = new ArrayList<>();
        for (Object doc : new Yaml().loadAll(Files.readString(path, StandardCharsets.UTF_8))) {
            if (doc instanceof Map<?, ?> map) {
                docs.add((Map<String, Object>) map);
            }
        }
        return docs;
    }

    private static Map<String, Object> findByKind(List<Map<String, Object>> docs, String kind) {
        return docs.stream()
                .filter(doc -> kind.equals(doc.get("kind")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Kubernetes/Istio manifest kind: " + kind));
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
