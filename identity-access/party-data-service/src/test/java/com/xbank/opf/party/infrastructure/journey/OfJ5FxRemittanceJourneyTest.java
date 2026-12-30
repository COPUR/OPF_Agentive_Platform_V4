package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.FxRemittanceService;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.FxRemittanceController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryFxRepositoryAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.math.BigDecimal;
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
 * OPF-33 (OF-J5): Executable end-to-end journey test for FX Remittance (Nebras v2.2, OF-17):
 * corridor onboarding, guaranteed FX quoting, sub-threshold straight-through settlement,
 * above-threshold HITL hold (blocking TPP and AGENT_FTE self-approval), CAS settlement,
 * bounded reads, and instant consent revocation.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-J5")})
@WebMvcTest(controllers = {
        ConsentController.class,
        FxRemittanceController.class
})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryFxRepositoryAdapter.class,
        OfJ5FxRemittanceJourneyTest.FxJourneyConfig.class
})
class OfJ5FxRemittanceJourneyTest {

    @TestConfiguration
    static class FxJourneyConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        FxRemittanceService fxRemittanceService(
                ConsentManagementService consentService,
                InMemoryFxRepositoryAdapter repo
        ) {
            return new FxRemittanceService(
                    consentService,
                    repo,
                    new BigDecimal("50000.00"),
                    new BigDecimal("250000.00"),
                    50,
                    true
            );
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOfJ5FxQuotesOnboardingRemittanceHitlAndRevocationJourney() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j5-gateway-cert".getBytes(StandardCharsets.UTF_8));

        String operatorToken = registerJwt("tok-j5-op", "ops-fx-1", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String agentFteToken = registerJwt("tok-j5-fte", "agent-fx-1", "AGENT_FTE", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-j5-cust", "cust-fx-1", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppFxToken = registerJwt("tok-j5-tpp-fx", "tpp-fx-1", "TPP", "opf-open-finance-api",
                "openfinance:fx", thumbprint);
        String tppInsOnlyToken = registerJwt("tok-j5-tpp-ins", "tpp-ins-1", "TPP", "opf-open-finance-api",
                "openfinance:insurance", thumbprint);

        // 1. Auth & scope fail-closed guards
        mockMvc.perform(get("/open-banking/v3.1/fx/remittances").header("X-Consent-ID", "c-none"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/open-banking/v3.1/fx/remittances")
                        .header("Authorization", "Bearer " + tppInsOnlyToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", "c-none"))
                .andExpect(status().isForbidden());

        // 2. Create & authorise fx consent
        MvcResult createConsent = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"fx\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(createConsent.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        // 3. FX Beneficiary / Corridor Onboarding (OF-17)
        MvcResult onboardRes = mockMvc.perform(post("/open-banking/v3.1/fx/onboarding")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j5-onb-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "corridor": "AED_TO_USD",
                                  "beneficiaryName": "Tariq Al Mansoor",
                                  "beneficiaryAccount": "US64SVBKUS6S3300958879",
                                  "kycTier": "ENHANCED"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j5-onb-1"))
                .andExpect(jsonPath("$.status").value("ONBOARDED"))
                .andReturn();
        String onboardingId = JSON.readTree(onboardRes.getResponse().getContentAsString()).path("onboardingId").asText();

        // 4. Null-safe 400 validation + Nebras v2.2 FX quote + idempotent replay
        mockMvc.perform(post("/open-banking/v3.1/fx/quotes")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j5-null-q")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetCurrency\":\"USD\",\"sourceAmount\":10000.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FX_REQUEST"));

        String quoteBody = """
                {
                  "corridor": "AED_TO_USD",
                  "sourceCurrency": "AED",
                  "targetCurrency": "USD",
                  "sourceAmount": 10000.00
                }
                """;
        MvcResult lowQuoteRes = mockMvc.perform(post("/open-banking/v3.1/fx/quotes")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j5-quote-low")
                        .header("X-FAPI-Interaction-ID", "fapi-j5-q-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j5-q-1"))
                .andExpect(jsonPath("$.nebrasSpecVersion").value("2.2"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        JsonNode lowQuoteJson = JSON.readTree(lowQuoteRes.getResponse().getContentAsString());
        String lowQuoteId = lowQuoteJson.path("quoteId").asText();

        // Idempotent replay
        mockMvc.perform(post("/open-banking/v3.1/fx/quotes")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j5-quote-low")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quoteId").value(lowQuoteId));

        // 5. Sub-threshold remittance settles immediately (201 SETTLED)
        mockMvc.perform(post("/open-banking/v3.1/fx/remittances")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j5-remit-low")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "onboardingId": "%s",
                                  "quoteId": "%s",
                                  "purposeCode": "FAMILY_MAINTENANCE"
                                }
                                """.formatted(onboardingId, lowQuoteId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.hitlRequired").value(false));

        // 6. Above-threshold quote triggers HITL hold (202 AWAITING_HITL), blocks AGENT_FTE/TPP, approves as operator
        MvcResult highQuoteRes = mockMvc.perform(post("/open-banking/v3.1/fx/quotes")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j5-quote-high")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "corridor": "AED_TO_USD",
                                  "sourceCurrency": "AED",
                                  "targetCurrency": "USD",
                                  "sourceAmount": 120000.00
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String highQuoteId = JSON.readTree(highQuoteRes.getResponse().getContentAsString()).path("quoteId").asText();

        MvcResult highRemitRes = mockMvc.perform(post("/open-banking/v3.1/fx/remittances")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j5-remit-high")
                        .header("X-FAPI-Interaction-ID", "fapi-j5-rem-high")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "onboardingId": "%s",
                                  "quoteId": "%s",
                                  "purposeCode": "CORPORATE_TREASURY"
                                }
                                """.formatted(onboardingId, highQuoteId)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j5-rem-high"))
                .andExpect(jsonPath("$.status").value("AWAITING_HITL"))
                .andExpect(jsonPath("$.hitlRequired").value(true))
                .andReturn();
        String highRemittanceId = JSON.readTree(highRemitRes.getResponse().getContentAsString()).path("remittanceId").asText();

        mockMvc.perform(post("/internal/sca/fx/remittances/{remittanceId}/hitl-approve", highRemittanceId)
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/sca/fx/remittances/{remittanceId}/hitl-approve", highRemittanceId)
                        .header("Authorization", "Bearer " + agentFteToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/sca/fx/remittances/{remittanceId}/hitl-approve", highRemittanceId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.hitlApprovedBy").value("ops-fx-1"))
                .andExpect(jsonPath("$.nebrasReceiptId").isNotEmpty());

        // 7. Bounded list happy path (200 count=2)
        mockMvc.perform(get("/open-banking/v3.1/fx/remittances")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));

        // 8. Instant consent revocation blocks subsequent FX reads
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        mockMvc.perform(get("/open-banking/v3.1/fx/remittances")
                        .header("Authorization", "Bearer " + tppFxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 9. OpenAPI 3.1 contract parity check for OF-J5 routes
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec)
                .contains("/open-banking/v3.1/fx/onboarding:")
                .contains("/open-banking/v3.1/fx/quotes:")
                .contains("/open-banking/v3.1/fx/remittances:")
                .contains("/open-banking/v3.1/fx/remittances/{remittanceId}:")
                .contains("/internal/sca/fx/remittances/{remittanceId}/hitl-approve:");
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
