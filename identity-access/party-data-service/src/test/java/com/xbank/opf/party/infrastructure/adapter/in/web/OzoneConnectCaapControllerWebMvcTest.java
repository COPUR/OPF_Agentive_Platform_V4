package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.OzoneConnectCaapService;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryCaapRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmCaapPiiCipherAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.ObjectMapper;

/**
 * OPF-70: WebMvc contract and security boundary tests for all 10 Ozone Connect CAAP v2.1 endpoints.
 */
@Tags({@Tag("mvp3"), @Tag("OPF-70")})
@WebMvcTest(controllers = {OzoneConnectCaapController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryCaapRepositoryAdapter.class,
        AesGcmCaapPiiCipherAdapter.class,
        OzoneConnectCaapControllerWebMvcTest.CaapTestConfig.class
})
class OzoneConnectCaapControllerWebMvcTest {

    @TestConfiguration
    static class CaapTestConfig {
        @Bean
        OzoneConnectCaapService ozoneConnectCaapService(
                InMemoryConsentRepository consentRepository,
                InMemoryCaapRepositoryAdapter caapRepository,
                AesGcmCaapPiiCipherAdapter piiCipher
        ) {
            return new OzoneConnectCaapService(consentRepository, caapRepository, piiCipher, 50, 300L, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-70-caap-lfi-cert".getBytes(StandardCharsets.UTF_8));
    private static final String BASE = "/internal/ozone-connect/caap/v2.1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InMemoryConsentRepository consentRepository;

    @Autowired
    private InMemoryCaapRepositoryAdapter caapRepository;

    @Autowired
    private AesGcmCaapPiiCipherAdapter piiCipher;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void stubTokens() {
        given(jwtDecoder.decode("lfi-caap-token")).willReturn(Jwt.withTokenValue("lfi-caap-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "caap-hub-lfi-01")
                .claim("aud", List.of("opf-internal-api"))
                .claim("opf_identity_type", "LFI")
                .claim("scope", "internal:caap.operations")
                .claim("client_id", "nebras-caap-hub")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode("tpp-forbidden-token")).willReturn(Jwt.withTokenValue("tpp-forbidden-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "tpp-caller-99")
                .claim("aud", List.of("opf-internal-api"))
                .claim("opf_identity_type", "TPP")
                .claim("scope", "internal:caap.operations")
                .claim("client_id", "tpp-caller-99")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());
    }

    @Test
    void caapAdoptingLfiExecutesAllTenCaapEndpointsAndEnforcesAuthAndOpenApi31Parity() throws Exception {
        consentRepository.save(Consent.create(
                "c-web-70",
                ConsentScope.parseRequired("accounts balances insurance"),
                Instant.now(),
                Duration.ofMinutes(20)
        ));
        caapRepository.saveHolding(new CaapCustomerHolding(
                "acc-web-1", "cust-web-70", "ACCOUNT", "Checking", "AED", "ACTIVE"));
        caapRepository.saveHolding(new CaapCustomerHolding(
                "pol-web-1", "cust-web-70", "POLICY", "Health Policy", "AED", "ACTIVE"));

        // Unauthenticated -> 401; TPP role -> 403
        mockMvc.perform(get(BASE + "/challenges/ch-none")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/challenges/ch-none")
                        .header("Authorization", "Bearer tpp-forbidden-token"))
                .andExpect(status().isForbidden());

        // 1. Register initialise -> 201
        String regBody = mockMvc.perform(post(BASE + "/registrations/initialise")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-reg-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"cust-web-70","lfiOrganisationId":"lfi-xbank","assuranceMethod":"UAE_PASS"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andReturn().getResponse().getContentAsString();
        String regId = objectMapper.readTree(regBody).path("registrationId").asText();

        // 2. Register complete -> 200
        mockMvc.perform(post(BASE + "/registrations/" + regId + "/complete")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-regc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assuranceReference":"uaepass-verified-70"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // 3. Account/policy listing -> 200
        mockMvc.perform(get(BASE + "/customers/cust-web-70/holdings").param("limit", "10")
                        .header("Authorization", "Bearer lfi-caap-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));

        // 4. PII decrypt -> 200
        String jwe = piiCipher.encryptPiiPayload("{\"customerId\":\"cust-web-70\"}");
        mockMvc.perform(post(BASE + "/pii/decrypt")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"compactJwe":"%s","purpose":"IDENTITY_VERIFICATION"}
                                """.formatted(jwe)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purpose").value("IDENTITY_VERIFICATION"));

        // 5. Consent augment -> 200
        mockMvc.perform(post(BASE + "/consents/c-web-70/augment")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-aug-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"cust-web-70","selectedAccountIds":["acc-web-1"],"selectedPolicyIds":["pol-web-1"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value("c-web-70"));

        // 6. Challenge initialise -> 201
        String chBody = mockMvc.perform(post(BASE + "/challenges/initialise")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-chi-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"consentId":"c-web-70","customerId":"cust-web-70","challengeChannel":"UAE_PASS_PUSH"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andReturn().getResponse().getContentAsString();
        String chId = objectMapper.readTree(chBody).path("challengeId").asText();

        // 7. Challenge query -> 200
        mockMvc.perform(get(BASE + "/challenges/" + chId)
                        .header("Authorization", "Bearer lfi-caap-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challengeId").value(chId));

        // 8. Challenge complete -> 200
        mockMvc.perform(post(BASE + "/challenges/" + chId + "/complete")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-chc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"outcome":"VERIFIED","verificationAssertion":"uaepass-sig-70"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));

        // 9. Consent validate -> 200
        mockMvc.perform(post(BASE + "/consents/c-web-70/validate")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"cust-web-70"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.consentStatus").value("Authorised"));

        // 10. Deregister -> 200
        mockMvc.perform(post(BASE + "/registrations/" + regId + "/deregister")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-dereg-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"SESSION_REVOKE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEREGISTERED"));

        // Negative HTTP mappings: 400 missing body, 404 unknown challenge, 409 idempotency conflict
        mockMvc.perform(post(BASE + "/registrations/initialise")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CAAP_REQUEST"));

        mockMvc.perform(get(BASE + "/challenges/ch-does-not-exist")
                        .header("Authorization", "Bearer lfi-caap-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CAAP_NOT_FOUND"));

        mockMvc.perform(post(BASE + "/registrations/initialise")
                        .header("Authorization", "Bearer lfi-caap-token")
                        .header("Idempotency-Key", "web-idem-reg-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"cust-web-70","lfiOrganisationId":"lfi-xbank","assuranceMethod":"BIOMETRIC"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAAP_IDEMPOTENCY_CONFLICT"));

        // OpenAPI 3.1 parity check for all 10 CAAP paths
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        Set<String> mappedPatterns = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream())
                .collect(Collectors.toSet());
        List<String> expectedPaths = List.of(
                BASE + "/registrations/initialise",
                BASE + "/registrations/{registrationId}/complete",
                BASE + "/registrations/{registrationId}/deregister",
                BASE + "/consents/{consentId}/augment",
                BASE + "/consents/{consentId}/validate",
                BASE + "/challenges/initialise",
                BASE + "/challenges/{challengeId}",
                BASE + "/challenges/{challengeId}/complete",
                BASE + "/pii/decrypt",
                BASE + "/customers/{customerId}/holdings"
        );
        for (String p : expectedPaths) {
            assertThat(spec).contains(p + ":");
            assertThat(mappedPatterns).contains(p);
        }
    }
}
