package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.VrpBillingService;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.VrpBillingController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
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
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-33 / OPF-37 (OF-J2): Executable end-to-end journey test for Open Finance
 * Bills & Subscriptions under VRP (OF-06, OF-07, OF-10, OF-22): server-side per-payment &
 * periodic limits, HITL gate for new creditors, idempotency, refunds restoring headroom,
 * disputes, and instant consent revocation across the Spring Security FAPI/JWT/mTLS chain.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-J2")})
@WebMvcTest(controllers = {
        ConsentController.class,
        VrpBillingController.class
})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryVrpRepositoryAdapter.class,
        OfJ2VrpBillsJourneyTest.VrpJourneyServicesConfig.class
})
class OfJ2VrpBillsJourneyTest {

    @TestConfiguration
    static class VrpJourneyServicesConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        VrpBillingService vrpBillingService(
                ConsentManagementService consentService,
                InMemoryVrpRepositoryAdapter vrpRepository
        ) {
            return new VrpBillingService(consentService, vrpRepository, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOfJ2VrpBillsCapsHitlRefundDisputeAndRevocationJourney() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j2-gateway-cert".getBytes(StandardCharsets.UTF_8));

        String operatorToken = registerJwt("tok-j2-operator", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-j2-customer", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppPispToken = registerJwt("tok-j2-tpp-pisp", "TPP", "opf-open-finance-api",
                "openfinance:payments", thumbprint);
        String tppAispOnlyToken = registerJwt("tok-j2-tpp-aisp", "TPP", "opf-open-finance-api",
                "openfinance:accounts.read", thumbprint);

        // 1. Security fail-closed: unauthenticated & wrong-scope TPP rejected
        mockMvc.perform(get("/open-banking/v3.1/vrp/mandates").header("X-Consent-ID", "c-none"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/open-banking/v3.1/vrp/mandates")
                        .header("Authorization", "Bearer " + tppAispOnlyToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", "c-none")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxSinglePaymentAmount\":500,\"periodicLimitAmount\":900,\"currency\":\"AED\",\"creditorAllowList\":[\"DEWA\"]}"))
                .andExpect(status().isForbidden());

        // 2. Agent creates payments consent; pre-authorisation VRP fails closed (409)
        MvcResult createRes = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"payments\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(createRes.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/open-banking/v3.1/vrp/mandates")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxSinglePaymentAmount\":500,\"periodicLimitAmount\":900,\"currency\":\"AED\",\"creditorAllowList\":[\"DEWA\",\"ETISALAT\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 3. Customer authorises VRP consent at LFI, then registers server-enforced VRP mandate caps
        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Authorised"));

        mockMvc.perform(post("/open-banking/v3.1/vrp/mandates")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j2-mandate-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "maxSinglePaymentAmount": 500.00,
                                  "periodicLimitAmount": 900.00,
                                  "currency": "AED",
                                  "creditorAllowList": ["DEWA", "ETISALAT"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j2-mandate-1"))
                .andExpect(jsonPath("$.remainingPeriodicLimit").value(900.00));

        // 4. Recurring bill payment to allow-listed biller DEWA settles immediately + is idempotent
        MvcResult firstPayRes = mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-dewa-001")
                        .header("X-FAPI-Interaction-ID", "fapi-j2-pay-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "creditorId": "DEWA",
                                  "billReference": "BILL-2026-12-DEWA",
                                  "amount": 400.00,
                                  "currency": "AED"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j2-pay-1"))
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andReturn();
        String firstPaymentId = JSON.readTree(firstPayRes.getResponse().getContentAsString()).path("paymentId").asText();

        // Idempotent replay returns exact same paymentId without double-charging
        mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-dewa-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorId\":\"DEWA\",\"billReference\":\"BILL-2026-12-DEWA\",\"amount\":400.00,\"currency\":\"AED\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").value(firstPaymentId));

        mockMvc.perform(get("/open-banking/v3.1/vrp/mandates")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.spentInPeriod").value(400.00))
                .andExpect(jsonPath("$.remainingPeriodicLimit").value(500.00));

        // 5. Server-side per-payment cap fails closed (422 VRP_LIMIT_EXCEEDED)
        mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-over-single")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorId\":\"ETISALAT\",\"billReference\":\"SUB-99\",\"amount\":550.00,\"currency\":\"AED\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VRP_LIMIT_EXCEEDED"));

        // 6. New unknown creditor hits HITL guardrail (202 AWAITING_HITL), cannot bypass via TPP role
        MvcResult hitlPayRes = mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-new-creditor-002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorId\":\"SALIK_NEW\",\"billReference\":\"SALIK-TOPUP-88\",\"amount\":300.00,\"currency\":\"AED\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("AWAITING_HITL"))
                .andExpect(jsonPath("$.hitlRequired").value(true))
                .andReturn();
        String hitlPaymentId = JSON.readTree(hitlPayRes.getResponse().getContentAsString()).path("paymentId").asText();

        mockMvc.perform(post("/internal/sca/vrp/payments/{paymentId}/hitl-approve", hitlPaymentId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/sca/vrp/payments/{paymentId}/hitl-approve", hitlPaymentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorId\":\"hitl-ops-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andExpect(jsonPath("$.hitlApprovedBy").value("hitl-ops-1"));

        // 7. Periodic limit cap enforced (remaining 200 AED, attempt 300 AED fails 422)
        mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-over-period")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorId\":\"ETISALAT\",\"billReference\":\"SUB-100\",\"amount\":300.00,\"currency\":\"AED\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VRP_LIMIT_EXCEEDED"));

        // 8. In-family refund restores period headroom (400 AED back -> 600 AED remaining), unlocking ETISALAT 300 AED
        mockMvc.perform(post("/open-banking/v3.1/vrp/payments/{paymentId}/refund", firstPaymentId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        MvcResult etisalatRes = mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-etisalat-003")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorId\":\"ETISALAT\",\"billReference\":\"SUB-101\",\"amount\":300.00,\"currency\":\"AED\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andReturn();
        String etisalatPaymentId = JSON.readTree(etisalatRes.getResponse().getContentAsString()).path("paymentId").asText();

        // 9. In-family dispute (OF-22) + bounded list read
        mockMvc.perform(post("/open-banking/v3.1/vrp/payments/{paymentId}/dispute", etisalatPaymentId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Duplicate roaming charge billed under VRP\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISPUTED"))
                .andExpect(jsonPath("$.disputeReason").value("Duplicate roaming charge billed under VRP"));

        mockMvc.perform(get("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3));

        // 10. Instant revocation immediately blocks subsequent VRP executions
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Revoked"));

        mockMvc.perform(post("/open-banking/v3.1/vrp/payments")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j2-after-revoke")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorId\":\"DEWA\",\"billReference\":\"BILL-REVOKED\",\"amount\":50.00,\"currency\":\"AED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 11. OpenAPI 3.1 parity check for OF-J2 routes
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec)
                .contains("/open-banking/v3.1/vrp/mandates:")
                .contains("/open-banking/v3.1/vrp/payments:")
                .contains("/open-banking/v3.1/vrp/payments/{paymentId}/refund:")
                .contains("/open-banking/v3.1/vrp/payments/{paymentId}/dispute:")
                .contains("/internal/sca/vrp/payments/{paymentId}/hitl-approve:");
    }

    private String registerJwt(
            String tokenValue,
            String identityType,
            String audience,
            String scope,
            String thumbprint
    ) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject("subject-" + identityType.toLowerCase())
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
