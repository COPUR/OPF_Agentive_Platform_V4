package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import java.time.Clock;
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
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentInitiationBindingControllerInputValidationTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentInitiationBindingControllerInputValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void returns400BadRequestForMalformedInputsAndPreservesConsentForValidRetry() throws Exception {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        // 1. Invalid IBAN -> 400 INVALID_CREDITOR_ACCOUNT
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-bad-iban")
                        .header("X-FAPI-Interaction-ID", "corr-138-bad-iban")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"INVALID-ACCOUNT\",\"amount\":100.00,\"currency\":\"AED\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CREDITOR_ACCOUNT"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 2. Invalid ISO-4217 currency -> 400 INVALID_CURRENCY_CODE
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-bad-curr")
                        .header("X-FAPI-Interaction-ID", "corr-138-bad-curr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":100.00,\"currency\":\"ZZZ\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENCY_CODE"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 3. Excess decimal scale -> 400 INVALID_AMOUNT_SCALE
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-bad-scale")
                        .header("X-FAPI-Interaction-ID", "corr-138-bad-scale")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":100.123,\"currency\":\"AED\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT_SCALE"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 4. Amount exceeding single-payment ceiling -> 400 AMOUNT_EXCEEDS_LIMIT
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-over-limit")
                        .header("X-FAPI-Interaction-ID", "corr-138-over-limit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":10000000.01,\"currency\":\"AED\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_LIMIT"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 5. Malformed Idempotency-Key -> 400 INVALID_IDEMPOTENCY_KEY
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "bad idem key!")
                        .header("X-FAPI-Interaction-ID", "corr-138-bad-idem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":100.00,\"currency\":\"AED\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 6. Malformed X-FAPI-Interaction-ID -> 400 INVALID_INTERACTION_ID
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-bad-ix")
                        .header("X-FAPI-Interaction-ID", "bad interaction id!")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":100.00,\"currency\":\"AED\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INTERACTION_ID"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 7. Malformed JSON payload -> 400 MALFORMED_PAYMENT_PAYLOAD
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-bad-json")
                        .header("X-FAPI-Interaction-ID", "corr-138-bad-json")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":\"not-a-number\",\"currency\":\"AED\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_PAYMENT_PAYLOAD"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 8. Subsequent valid request against the same consent succeeds -> 201 Created
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-138-valid-after-errors")
                        .header("X-FAPI-Interaction-ID", "corr-138-valid-after-errors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"ae070331234567890123456\",\"amount\":150.00,\"currency\":\"aed\"}")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.creditorAccount").value("AE070331234567890123456"))
                .andExpect(jsonPath("$.currency").value("AED"))
                .andExpect(jsonPath("$.status").value("INITIATED"));
    }

    private static JwtRequestPostProcessor pispJwt(String consentId) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-pisp-138")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-138")))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                        new SimpleGrantedAuthority("IDENTITY_TPP"));
    }

    @TestConfiguration
    static class TestBeansConfig {
        @Bean
        InMemoryConsentRepository inMemoryConsentRepository() {
            return new InMemoryConsentRepository();
        }

        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repo) {
            return new ConsentManagementService(repo, 60L);
        }

        @Bean
        InMemoryPaymentInitiationBindingAdapter inMemoryPaymentInitiationBindingAdapter() {
            return new InMemoryPaymentInitiationBindingAdapter();
        }

        @Bean
        InMemoryPaymentConsentBindingAuditAdapter inMemoryPaymentConsentBindingAuditAdapter() {
            return new InMemoryPaymentConsentBindingAuditAdapter();
        }

        @Bean
        BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryPaymentInitiationBindingAdapter bindingAdapter,
                InMemoryPaymentConsentBindingAuditAdapter auditAdapter
        ) {
            return new PaymentInitiationConsentBindingService(
                    consentRepository,
                    bindingAdapter,
                    auditAdapter,
                    Clock.systemUTC()
            );
        }
    }
}
