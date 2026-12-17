package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.InsuranceOrchestrationService;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.InsuranceController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryInsuranceRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmInsurancePayloadCipherAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-33 (OF-J4): Executable end-to-end journey test for Insurance comparison to issuance
 * (OF-15, OF-16, OF-21): consented policy read with AES-256-GCM JWE premium encryption,
 * multi-LFI quote request and ranking, human-only quote acceptance (blocking TPP and AGENT_FTE),
 * signed issuance webhook tracking, and instant consent revocation.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-J4")})
@WebMvcTest(controllers = {
        ConsentController.class,
        InsuranceController.class
})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryInsuranceRepositoryAdapter.class,
        AesGcmInsurancePayloadCipherAdapter.class,
        OfJ4InsuranceJourneyTest.InsuranceJourneyConfig.class
})
class OfJ4InsuranceJourneyTest {

    @TestConfiguration
    static class InsuranceJourneyConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        InsuranceOrchestrationService insuranceOrchestrationService(
                ConsentManagementService consentService,
                InMemoryInsuranceRepositoryAdapter repo,
                AesGcmInsurancePayloadCipherAdapter cipherAdapter
        ) {
            return new InsuranceOrchestrationService(consentService, repo, cipherAdapter, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOfJ4InsuranceComparisonHumanAcceptanceJweAndWebhookIssuanceJourney() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j4-gateway-cert".getBytes(StandardCharsets.UTF_8));

        String operatorToken = registerJwt("tok-j4-op", "ops-ins-1", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String agentFteToken = registerJwt("tok-j4-fte", "agent-ins-1", "AGENT_FTE", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-j4-cust", "cust-ins-1", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppInsToken = registerJwt("tok-j4-tpp-ins", "tpp-agg-1", "TPP", "opf-open-finance-api",
                "openfinance:insurance", thumbprint);
        String tppPayOnlyToken = registerJwt("tok-j4-tpp-pay", "tpp-pay-1", "TPP", "opf-open-finance-api",
                "openfinance:payments", thumbprint);

        // 1. Auth & scope fail-closed guards
        mockMvc.perform(get("/open-banking/v3.1/insurance/policies").header("X-Consent-ID", "c-none"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/open-banking/v3.1/insurance/policies")
                        .header("Authorization", "Bearer " + tppPayOnlyToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", "c-none"))
                .andExpect(status().isForbidden());

        // 2. Create & authorise insurance consent
        MvcResult createConsent = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"insurance\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(createConsent.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        // 3. OF-15: Read consented insurance policies with AES-256-GCM JWE premium encryption
        MvcResult policiesRes = mockMvc.perform(get("/open-banking/v3.1/insurance/policies")
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j4-pol-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j4-pol-1"))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.items[0].sector").value("MOTOR"))
                .andReturn();
        JsonNode polBody = JSON.readTree(policiesRes.getResponse().getContentAsString());
        String policyJwe = polBody.path("items").get(0).path("premiumDataJwe").asText();
        assertThat(policyJwe.split("\\.")).hasSize(5);
        assertThat(polBody.path("items").get(0).has("plaintextPremium")).isFalse();

        // 4. OF-16: Null-safe 400 validation + idempotent multi-LFI quote comparison with JWE premium
        mockMvc.perform(post("/open-banking/v3.1/insurance/quotes")
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j4-null-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"AED\",\"lfiIds\":[\"LFI-SUKOON\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INSURANCE_REQUEST"));

        String quoteBody = """
                {
                  "sector": "MOTOR",
                  "coverageDetails": "Comprehensive UAE GCC 2026 Sedan",
                  "sumInsured": 120000.00,
                  "currency": "AED",
                  "lfiIds": ["LFI-SUKOON", "LFI-ADNIC"]
                }
                """;
        MvcResult quoteRes = mockMvc.perform(post("/open-banking/v3.1/insurance/quotes")
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j4-quote-001")
                        .header("X-FAPI-Interaction-ID", "fapi-j4-q-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j4-q-1"))
                .andExpect(jsonPath("$.status").value("QUOTED"))
                .andExpect(jsonPath("$.quotes.length()").value(2))
                .andReturn();
        JsonNode quoteJson = JSON.readTree(quoteRes.getResponse().getContentAsString());
        String quoteRequestId = quoteJson.path("quoteRequestId").asText();
        String bestQuoteId = quoteJson.path("bestQuoteId").asText();
        assertThat(bestQuoteId).isNotBlank();
        assertThat(quoteJson.path("quotes").get(0).path("premiumDataJwe").asText().split("\\.")).hasSize(5);

        // Idempotent replay returns identical quoteRequestId
        mockMvc.perform(post("/open-banking/v3.1/insurance/quotes")
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j4-quote-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quoteRequestId").value(quoteRequestId));

        // 5. Guardrail: Human accepts quote — TPP and AGENT_FTE are blocked (403); CUSTOMER succeeds (200)
        mockMvc.perform(post("/internal/sca/insurance/quotes/{quoteRequestId}/accept", quoteRequestId)
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quoteId\":\"%s\"}".formatted(bestQuoteId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/sca/insurance/quotes/{quoteRequestId}/accept", quoteRequestId)
                        .header("Authorization", "Bearer " + agentFteToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quoteId\":\"%s\"}".formatted(bestQuoteId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/sca/insurance/quotes/{quoteRequestId}/accept", quoteRequestId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quoteId\":\"%s\"}".formatted(bestQuoteId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUOTE_ACCEPTED"))
                .andExpect(jsonPath("$.acceptedQuoteId").value(bestQuoteId))
                .andExpect(jsonPath("$.acceptedBy").value("cust-ins-1"));

        // 6. OF-21: Carrier issuance event + signed webhook tracking via CloudEvents
        mockMvc.perform(post("/internal/sca/insurance/webhooks/issuance")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "evt-iss-001",
                                  "quoteRequestId": "%s",
                                  "issuedPolicyNumber": "POL-UAE-2026-9901"
                                }
                                """.formatted(quoteRequestId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.issuedPolicyNumber").value("POL-UAE-2026-9901"));

        mockMvc.perform(get("/open-banking/v3.1/insurance/quotes/{quoteRequestId}", quoteRequestId)
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.issuedPolicyNumber").value("POL-UAE-2026-9901"))
                .andExpect(jsonPath("$.webhookEvents.length()").value(2))
                .andExpect(jsonPath("$.webhookEvents[1].ceType").value("ae.opf.insurance.policy.issued.v1"))
                .andExpect(jsonPath("$.webhookEvents[1].hmacSignature").isNotEmpty());

        // 7. Instant revocation blocks subsequent insurance operations
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        mockMvc.perform(get("/open-banking/v3.1/insurance/policies")
                        .header("Authorization", "Bearer " + tppInsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 8. OpenAPI 3.1 contract parity check for OF-J4 routes
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec)
                .contains("/open-banking/v3.1/insurance/policies:")
                .contains("/open-banking/v3.1/insurance/quotes:")
                .contains("/open-banking/v3.1/insurance/quotes/{quoteRequestId}:")
                .contains("/internal/sca/insurance/quotes/{quoteRequestId}/accept:")
                .contains("/internal/sca/insurance/webhooks/issuance:");
    }

    private String registerJwt(
            String tokenValue,
            String subject,
            String identityType,
            String audience,
            String scope,
            String thumbprint
    ) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject(subject)
                .audience(List.of(audience))
                .issuedAt(now.minusSeconds(10))
                .expiresAt(now.plusSeconds(300))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("client_id", "al-tareq-client-1")
                .claim("cnf", Map.of("x5t#S256", thumbprint))
                .build();
        given(jwtDecoder.decode(tokenValue)).willReturn(jwt);
        return tokenValue;
    }
}
