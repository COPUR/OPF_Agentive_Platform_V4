package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.ManageTppSandboxLocalO3UseCase;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppSandboxLocalO3Controller;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppLocalO3AuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppLocalO3PreparationStoreAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.JcaTppLocalO3CryptoAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * OPF-142 WebMvc HTTP security, RBAC separation, idempotency, local O3 prepare/verify round-trip,
 * fail-closed hosted O3 rejection, and OpenAPI 3.1 contract parity tests.
 */
@WebMvcTest(controllers = {
        TppSandboxLocalO3Controller.class
})
@Import({
        ApiSecurityConfig.class,
        TppSandboxLocalO3WebMvcTest.TestBeans.class
})
@TestPropertySource(properties = {
        "opf.tpp-sandbox.o3-local.enabled=true",
        "opf.tpp-sandbox.o3-local.reject-hosted-o3-utils=true",
        "opf.tpp-sandbox.o3-local.default-issuer=https://auth1.altareq1.sandbox.example.test",
        "opf.tpp-sandbox.o3-local.max-jwt-ttl-seconds=300",
        "opf.tpp-sandbox.o3-local.max-items=50",
        "opf.security.require-mtls-header-binding=true"
})
class TppSandboxLocalO3WebMvcTest {

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TestConfiguration
    static class TestBeans {
        @Bean
        JcaTppLocalO3CryptoAdapter jcaTppLocalO3CryptoAdapter() {
            return new JcaTppLocalO3CryptoAdapter();
        }

        @Bean
        InMemoryTppLocalO3PreparationStoreAdapter tppLocalO3StoreAdapter(PartyModuleProperties properties) {
            return new InMemoryTppLocalO3PreparationStoreAdapter(properties.getTppSandbox().getO3Local().getMaxItems());
        }

        @Bean
        InMemoryTppLocalO3AuditAdapter tppLocalO3AuditAdapter() {
            return new InMemoryTppLocalO3AuditAdapter();
        }

        @Bean
        ManageTppSandboxLocalO3UseCase manageTppSandboxLocalO3UseCase(
                PartyModuleProperties properties,
                JcaTppLocalO3CryptoAdapter cryptoAdapter,
                InMemoryTppLocalO3PreparationStoreAdapter storeAdapter,
                InMemoryTppLocalO3AuditAdapter auditAdapter
        ) {
            return new PartyCapacityConfig().manageTppSandboxLocalO3UseCase(
                    properties, cryptoAdapter, storeAdapter, auditAdapter
            );
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void enforcesAuthRbacLocalO3PrepareVerifyIdempotencyAndHostedO3BlockOverHttp() throws Exception {
        byte[] tppCert = "tpp-local-o3-sandbox-mtls-cert".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(tppCert);

        String prepareBody = """
                {
                  "specRelease": "v2.2-rc2",
                  "clientId": "tpp-nebras-sandbox-01",
                  "issuer": "https://auth1.altareq1.sandbox.example.test",
                  "signingKid": "tpp-sig-kid-2026",
                  "lfiEncryptionKid": "lfi-enc-kid-2026",
                  "redirectUri": "https://tpp.sandbox.example.test/oauth/callback",
                  "scope": "openid accounts payments",
                  "responseType": "code",
                  "consentId": "cns-uae-http-001",
                  "creditorIban": "AE070331234567890123456",
                  "userName": "Al Tariq Treasury Ops",
                  "tradingName": "Al Tariq Retail LLC",
                  "creditorName": "Al Tariq Merchant Settlement",
                  "paymentContextCode": "EcommerceGoods",
                  "pkceCodeVerifier": "nebras_tpp_local_o3_pkce_verifier_0123456789_abcdefg",
                  "state": "state-http-001",
                  "nonce": "nonce-http-001",
                  "ttlSeconds": 300,
                  "useHostedO3Utils": false
                }
                """;

        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/portal/sandbox/tpp/o3-local/templates"))
                .andExpect(status().isUnauthorized());

        // 2. Customer identity -> 403 (sandbox limited to TPP and INTERNAL_OPERATOR with portal:tpp.apply)
        mockMvc.perform(post("/portal/sandbox/tpp/o3-local/prepare")
                        .header("Idempotency-Key", "idem-http-o3-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(prepareBody)
                        .with(customerJwt(thumbprint)))
                .andExpect(status().isForbidden());

        // 3. Authorized TPP fetches published local Postman templates -> 200 OK
        mockMvc.perform(get("/portal/sandbox/tpp/o3-local/templates")
                        .header("X-FAPI-Interaction-ID", "fapi-o3-tpl-001")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-o3-tpl-001"))
                .andExpect(jsonPath("$.hostedO3UtilitiesDeprecated").value(true))
                .andExpect(jsonPath("$.executionMode").value("LOCAL_FUNCTIONS_ONLY"))
                .andExpect(jsonPath("$.steps.length()").value(3));

        // 4. Authorized TPP prepares local O3 bundle -> 201 Created
        MvcResult createRes = mockMvc.perform(post("/portal/sandbox/tpp/o3-local/prepare")
                        .header("Idempotency-Key", "idem-http-o3-1")
                        .header("X-FAPI-Interaction-ID", "fapi-o3-prep-001")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(prepareBody)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.hostedO3CallsCount").value(0))
                .andExpect(jsonPath("$.executionMode").value("LOCAL_FUNCTIONS_ONLY"))
                .andExpect(jsonPath("$.executedSteps.length()").value(3))
                .andReturn();

        JsonNode createdJson = JSON.readTree(createRes.getResponse().getContentAsString());

        // 5. Idempotent replay -> 200 OK with X-Idempotent-Replay: true
        mockMvc.perform(post("/portal/sandbox/tpp/o3-local/prepare")
                        .header("Idempotency-Key", "idem-http-o3-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(prepareBody)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 6. Cryptographic verification over HTTP -> 200 OK with allValid=true
        String verifyBody = JSON.writeValueAsString(Map.of(
                "expectedClientId", "tpp-nebras-sandbox-01",
                "expectedIssuer", "https://auth1.altareq1.sandbox.example.test",
                "expectedCreditorIban", "AE070331234567890123456",
                "expectedUserName", "Al Tariq Treasury Ops",
                "expectedTradingName", "Al Tariq Retail LLC",
                "encryptedPiiJwe", createdJson.path("encryptedPiiJwe").asText(),
                "parRequestObjectJwt", createdJson.path("parRequestObjectJwt").asText(),
                "clientAssertionJwt", createdJson.path("clientAssertionJwt").asText()
        ));
        mockMvc.perform(post("/portal/sandbox/tpp/o3-local/verify")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allValid").value(true))
                .andExpect(jsonPath("$.audMatchesIssuer").value(true))
                .andExpect(jsonPath("$.hostedO3CallsCount").value(0));

        // 7. Hosted O3 attempt -> 400 Bad Request fail-closed
        String hostedAttempt = prepareBody.replace("\"useHostedO3Utils\": false",
                "\"useHostedO3Utils\": true, \"hostedO3EndpointOverride\": \"https://sandbox.o3.example.test/o3/v1.0/message-signature\"");
        mockMvc.perform(post("/portal/sandbox/tpp/o3-local/prepare")
                        .header("Idempotency-Key", "idem-http-o3-hosted-block")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(hostedAttempt)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("HOSTED_O3_UTILITIES_DEPRECATED_LOCAL_ONLY"));

        // 8. List preparations + audit trail
        mockMvc.perform(get("/portal/sandbox/tpp/o3-local/preparations")
                        .queryParam("limit", "10")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1));

        mockMvc.perform(get("/portal/sandbox/tpp/o3-local/audit-trail")
                        .queryParam("limit", "20")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(tppSandboxJwt(thumbprint)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.entries").isArray());

        // 9. OpenAPI 3.1 contract parity
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec).contains("/portal/sandbox/tpp/o3-local/templates:");
        assertThat(spec).contains("/portal/sandbox/tpp/o3-local/prepare:");
        assertThat(spec).contains("/portal/sandbox/tpp/o3-local/verify:");
        assertThat(spec).contains("/portal/sandbox/tpp/o3-local/preparations:");
        assertThat(spec).contains("/portal/sandbox/tpp/o3-local/audit-trail:");
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor tppSandboxJwt(
            String thumbprint
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer(ISSUER)
                        .subject("tpp-conformance-01")
                        .audience(List.of("opf-developer-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-nebras-sandbox-01")
                        .claim("opf_identity_type", "TPP")
                        .claim("scope", "portal:tpp.apply")
                        .claim("cnf", Map.of("x5t#S256", thumbprint)))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_portal:tpp.apply"),
                        new SimpleGrantedAuthority("IDENTITY_TPP"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor customerJwt(
            String thumbprint
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer(ISSUER)
                        .subject("customer-01")
                        .audience(List.of("opf-internal-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "customer-app-01")
                        .claim("opf_identity_type", "CUSTOMER")
                        .claim("scope", "internal:consent.manage")
                        .claim("cnf", Map.of("x5t#S256", thumbprint)))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_internal:consent.manage"),
                        new SimpleGrantedAuthority("IDENTITY_CUSTOMER"));
    }
}
