package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentInputValidationPolicy;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import java.math.BigDecimal;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * WebMvc and Spring Security filter-chain tests for OPF-155 payment initiation input validation,
 * preflight validation endpoint, malformed JSON/query parameter handlers, and kill switch.
 */
@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentConsentBindingInputValidationControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentConsentBindingInputValidationControllerTest {

    private static final String TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String TRACE_ID = "7cf92f3577b34da6a3ce929d0e0e4799";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void validatesPreflightRejectsMalformedPaymentsJsonAndQueryParamsThroughSecurityChain() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        // 1. Valid preflight input validation -> 200 OK with masked IBAN + audit hash
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/validate-input", consent.consentId())
                        .header("Idempotency-Key", "idem-155-web-1")
                        .header("X-FAPI-Interaction-ID", "ix-155-web-1")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":250.50,\"currency\":\"aed\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Input-Validation-Status", "VALID"))
                .andExpect(header().string("X-FAPI-Interaction-ID", "ix-155-web-1"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.maskedCreditorAccount").value("AE07****3456"))
                .andExpect(jsonPath("$.normalizedCurrency").value("AED"))
                .andExpect(jsonPath("$.primaryReasonCode").value("PAYMENT_INPUT_VALID"))
                .andExpect(jsonPath("$.violationCount").value(0));

        // 2. Invalid preflight payload aggregates violations -> 400 Bad Request (no unsafe interaction echo)
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/validate-input", consent.consentId())
                        .header("Idempotency-Key", "bad key!")
                        .header("X-FAPI-Interaction-ID", "bad interaction!")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE980331234567890123456\",\"amount\":10.999,\"currency\":\"ZZZ\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Input-Validation-Status", "INVALID"))
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().string("X-Payment-Retryable", "false"))
                .andExpect(header().doesNotExist("X-FAPI-Interaction-ID"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.violationCount").value(5));

        // 3. Malformed JSON on POST /payments -> 400 MALFORMED_REQUEST_PAYLOAD with traceparent
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-155-web-2")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":\"not-a-number\",\"currency\":\"AED\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().string("X-Payment-Retryable", "false"))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST_PAYLOAD"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));

        // 4. Invalid IBAN checksum on POST /payments -> 403 INVALID_CREDITOR_ACCOUNT
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-155-web-3")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE980331234567890123456\",\"amount\":100.00,\"currency\":\"AED\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("INVALID_CREDITOR_ACCOUNT"));

        // 5. Unsupported ISO 4217 currency on POST /payments -> 403 INVALID_CURRENCY
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-155-web-4")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":100.00,\"currency\":\"XXX\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_CURRENCY"));

        // 6. Malformed X-FAPI-Interaction-ID -> 403 INVALID_INTERACTION_ID (never reflected)
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-155-web-5")
                        .header("X-FAPI-Interaction-ID", "Bearer eyJmalicious")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":100.00,\"currency\":\"AED\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("X-FAPI-Interaction-ID"))
                .andExpect(jsonPath("$.code").value("INVALID_INTERACTION_ID"));

        // 7. Non-integer query parameter on diagnostics/failures -> 400 INVALID_QUERY_PARAMETER
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/diagnostics/failures", consent.consentId())
                        .param("limit", "abc")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.code").value("INVALID_QUERY_PARAMETER"));

        // 8. Malformed consentId / idempotencyKey on GET /audit-trail -> 400 INVALID_CONSENT_ID / INVALID_IDEMPOTENCY_KEY
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", "bad$consent")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.code").value("INVALID_CONSENT_ID"));

        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .queryParam("idempotencyKey", "bad key!")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        // 9. Unauthenticated preflight fails closed with 401 Unauthorized
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/validate-input", consent.consentId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":10.00,\"currency\":\"AED\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WhenPaymentInputValidationKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentManagementService cm = new ConsentManagementService(repo, 60L);
        Consent consent = cm.authorizeConsent(cm.createConsent("payments", Duration.ofHours(1)).consentId());
        PaymentInputValidationPolicy disabledPolicy = new PaymentInputValidationPolicy(
                false, 128, 128, 128, new BigDecimal("1000000.00"), 2, true,
                PaymentInputValidationPolicy.DEFAULT_ALLOWED_CURRENCIES, false);
        PaymentInitiationConsentBindingService disabled = new PaymentInitiationConsentBindingService(
                repo,
                new InMemoryPaymentInitiationBindingAdapter(),
                new InMemoryPaymentConsentBindingAuditAdapter(),
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.systemUTC(),
                true,
                20,
                0.25d,
                4,
                disabledPolicy
        );
        PaymentInitiationBindingController controller = new PaymentInitiationBindingController(disabled);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(controller).build();

        standalone.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/validate-input", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":10.00,\"currency\":\"AED\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Payment-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("PAYMENT_INPUT_VALIDATION_DISABLED"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validPispJwt(
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-pisp-155")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-155")))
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
        InMemoryPaymentBindingObservabilityAdapter inMemoryPaymentBindingObservabilityAdapter() {
            return new InMemoryPaymentBindingObservabilityAdapter();
        }

        @Bean
        BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryPaymentInitiationBindingAdapter bindingAdapter,
                InMemoryPaymentConsentBindingAuditAdapter auditAdapter,
                InMemoryPaymentBindingObservabilityAdapter observabilityAdapter
        ) {
            return new PaymentInitiationConsentBindingService(
                    consentRepository,
                    bindingAdapter,
                    auditAdapter,
                    observabilityAdapter,
                    Clock.systemUTC(),
                    true,
                    20,
                    0.80d,
                    4,
                    PaymentInputValidationPolicy.defaults()
            );
        }
    }
}
