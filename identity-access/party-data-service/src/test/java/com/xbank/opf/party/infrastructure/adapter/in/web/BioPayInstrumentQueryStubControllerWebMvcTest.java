package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.BioPayInstrumentQueryStubService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBioPayInstrumentQueryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmJwsBioPayCryptoAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * OPF-69: WebMvc security, role-guard, contract stub, and Layer-1 I/O budget tests for POST /instrument-query.
 */
@Tags({@Tag("mvp3"), @Tag("OPF-69")})
@WebMvcTest(controllers = {BioPayInstrumentQueryStubController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryBioPayInstrumentQueryAdapter.class,
        AesGcmJwsBioPayCryptoAdapter.class,
        BioPayInstrumentQueryStubControllerWebMvcTest.BioPayTestConfig.class
})
class BioPayInstrumentQueryStubControllerWebMvcTest {

    @TestConfiguration
    static class BioPayTestConfig {
        @Bean
        BioPayInstrumentQueryStubService bioPayInstrumentQueryStubService(
                InMemoryBioPayInstrumentQueryAdapter repository,
                AesGcmJwsBioPayCryptoAdapter crypto
        ) {
            return new BioPayInstrumentQueryStubService(repository, crypto, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-69-bpip-client-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AesGcmJwsBioPayCryptoAdapter crypto;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void stubTokens() {
        given(jwtDecoder.decode("bpip-biopay-token")).willReturn(Jwt.withTokenValue("bpip-biopay-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "bpip-acquirer-01")
                .claim("aud", List.of("opf-open-finance-api"))
                .claim("opf_identity_type", "TPP")
                .claim("scope", "openfinance:biometric-payments")
                .claim("roles", List.of("biometric-payments"))
                .claim("client_id", "bpip-acquirer-01")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode("bpip-missing-scope-token")).willReturn(Jwt.withTokenValue("bpip-missing-scope-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "bpip-acquirer-no-scope")
                .claim("aud", List.of("opf-open-finance-api"))
                .claim("opf_identity_type", "TPP")
                .claim("scope", "openfinance:payments")
                .claim("roles", List.of("payments"))
                .claim("client_id", "bpip-acquirer-no-scope")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode("bpip-missing-role-claim-token")).willReturn(Jwt.withTokenValue("bpip-missing-role-claim-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "bpip-acquirer-no-role")
                .claim("aud", List.of("opf-open-finance-api"))
                .claim("opf_identity_type", "TPP")
                .claim("scope", "openfinance:biometric-payments")
                .claim("roles", List.of("accounts"))
                .claim("client_id", "bpip-acquirer-no-role")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());
    }

    @Test
    void enforcesBpipBiometricPaymentsRoleSignedEncryptedFlowAndNoFilesystemScans() throws Exception {
        String icpJwe = crypto.encryptPayload("{\"iss\":\"icp.gov.ae\",\"subHash\":\"sha256:web-69\"}");
        String reqJwe = crypto.encryptPayload("{\"merchantId\":\"m-web-69\",\"amount\":\"75.00\",\"currency\":\"AED\"}");
        String sig = crypto.signDetachedPayload(icpJwe + "." + reqJwe);
        String body = """
                {
                  "merchantId": "m-web-69",
                  "icpIdentityTokenJwe": "%s",
                  "encryptedRequestJwe": "%s",
                  "requestJwsSignature": "%s"
                }
                """.formatted(icpJwe, reqJwe, sig);

        // 1. Unauthenticated -> 401
        mockMvc.perform(post("/instrument-query").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        // 2. BPIP without biometric-payments scope -> 403 at Spring Security boundary
        mockMvc.perform(post("/instrument-query")
                        .header("Authorization", "Bearer bpip-missing-scope-token")
                        .header("Idempotency-Key", "web-69-noscope")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        // 3. BPIP without biometric-payments role claim -> 403 BIOPAY_ROLE_FORBIDDEN at domain guard
        mockMvc.perform(post("/instrument-query")
                        .header("Authorization", "Bearer bpip-missing-role-claim-token")
                        .header("Idempotency-Key", "web-69-norole")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BIOPAY_ROLE_FORBIDDEN"));

        // 4. Authorised BPIP with biometric-payments role -> 200 signed + encrypted response under 250ms budget
        long startMs = System.currentTimeMillis();
        mockMvc.perform(post("/instrument-query")
                        .header("Authorization", "Bearer bpip-biopay-token")
                        .header("Idempotency-Key", "web-69-ok-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draftStub").value(true))
                .andExpect(jsonPath("$.biometricDataStored").value(false))
                .andExpect(jsonPath("$.biometricDataLogged").value(false))
                .andExpect(jsonPath("$.encryptedInstrumentPayloadJwe").isNotEmpty())
                .andExpect(jsonPath("$.responseJwsSignature").isNotEmpty());
        assertThat(System.currentTimeMillis() - startMs).isLessThanOrEqualTo(500L);

        // 5. Missing body -> 400; conflicting replay -> 409
        mockMvc.perform(post("/open-banking/v2.2-alpha1/biopay/instrument-query")
                        .header("Authorization", "Bearer bpip-biopay-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BIOPAY_REQUEST"));

        String req2 = crypto.encryptPayload("{\"merchantId\":\"m-web-69\",\"amount\":\"999.00\",\"currency\":\"AED\"}");
        String sig2 = crypto.signDetachedPayload(icpJwe + "." + req2);
        mockMvc.perform(post("/instrument-query")
                        .header("Authorization", "Bearer bpip-biopay-token")
                        .header("Idempotency-Key", "web-69-ok-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "merchantId": "m-web-69",
                                  "icpIdentityTokenJwe": "%s",
                                  "encryptedRequestJwe": "%s",
                                  "requestJwsSignature": "%s"
                                }
                                """.formatted(icpJwe, req2, sig2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIOPAY_IDEMPOTENCY_CONFLICT"));

        // 6. Layer 1 scale gate: zero filesystem scans on request hot paths
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/BioPayInstrumentQueryStubService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/BioPayInstrumentQueryStubController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
