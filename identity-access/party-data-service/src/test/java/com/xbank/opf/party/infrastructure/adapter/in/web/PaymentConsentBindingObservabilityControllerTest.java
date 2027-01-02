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
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * WebMvc and Spring Security filter-chain tests for OPF-148 observable payment initiation consent
 * binding failures, W3C traceparent propagation, failure headers, and operational diagnostics endpoints.
 */
@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentConsentBindingObservabilityControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentConsentBindingObservabilityControllerTest {

    private static final String TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String TRACE_ID = "7cf92f3577b34da6a3ce929d0e0e4799";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void propagatesTraceparentEmitsFailureHeadersAndServesPaymentObservabilityDiagnostics() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        String payload = """
                {
                  "creditorAccount": "AE070331234567890123456",
                  "amount": 250.00,
                  "currency": "AED"
                }
                """;

        // 1. Initial payment binding -> 201 Created preserving valid W3C traceparent
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-148-http-1")
                        .header("X-FAPI-Interaction-ID", "ix-148-01")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isCreated())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"));

        // 2. Idempotent retry -> 200 OK preserving traceparent
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-148-http-1")
                        .header("X-FAPI-Interaction-ID", "ix-148-02")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(header().exists("X-Audit-Chain-Hash"));

        // 3. Mutated payload with same Idempotency-Key -> 409 Conflict + IDEMPOTENCY_CONFLICT + traceparent
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-148-http-1")
                        .header("X-FAPI-Interaction-ID", "ix-148-03")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":999.00,\"currency\":\"AED\"}")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isConflict())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "IDEMPOTENCY_CONFLICT"))
                .andExpect(header().string("X-Payment-Retryable", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_CONFLICT"))
                .andExpect(jsonPath("$.failureCategory").value("IDEMPOTENCY_CONFLICT"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));

        // 4. Replayed single-use consent with new key -> 403 Forbidden + REPLAY_VIOLATION + traceparent
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-148-http-2")
                        .header("X-FAPI-Interaction-ID", "ix-148-04")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "REPLAY_VIOLATION"))
                .andExpect(header().string("X-Payment-Retryable", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("CONSENT_ALREADY_CONSUMED"))
                .andExpect(jsonPath("$.failureCategory").value("REPLAY_VIOLATION"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));

        // 5. Audit trail endpoint preserves traceparent
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(4));

        // 6. GET /diagnostics returns bounded operational snapshot under security filter chain
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/diagnostics")
                        .header("X-FAPI-Interaction-ID", "ix-148-05")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Observability-Health", "HEALTHY"))
                .andExpect(jsonPath("$.auditChainVerified").value(true))
                .andExpect(jsonPath("$.totalRequests").value(4))
                .andExpect(jsonPath("$.grantedCount").value(1))
                .andExpect(jsonPath("$.idempotentReplayCount").value(1))
                .andExpect(jsonPath("$.deniedCount").value(2))
                .andExpect(jsonPath("$.conflictCount").value(1))
                .andExpect(jsonPath("$.replayViolationCount").value(1))
                .andExpect(jsonPath("$.recentFailures.length()").value(2));

        // 7. GET /{consentId}/diagnostics/failures?limit=2 returns bounded consent failure diagnostics
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/diagnostics/failures", consent.consentId())
                        .param("limit", "2")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.limit").value(2))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.failures[0].reasonCode").value("IDEMPOTENCY_PAYLOAD_CONFLICT"))
                .andExpect(jsonPath("$.failures[1].reasonCode").value("CONSENT_ALREADY_CONSUMED"));

        // 8. Out-of-bounds limit fails closed with 400 Bad Request
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/diagnostics/failures", consent.consentId())
                        .param("limit", "999")
                        .with(validPispJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_DIAGNOSTIC_LIMIT"));

        // 9. Unauthenticated diagnostics request fails closed with 401 Unauthorized
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/diagnostics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WhenPaymentObservabilityKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        PaymentInitiationConsentBindingService disabled = new PaymentInitiationConsentBindingService(
                repo,
                new InMemoryPaymentInitiationBindingAdapter(),
                new InMemoryPaymentConsentBindingAuditAdapter(),
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.systemUTC(),
                false,
                20,
                0.25d,
                4
        );
        PaymentInitiationBindingController disabledController = new PaymentInitiationBindingController(disabled);
        MockMvc standalone = org.springframework.test.web.servlet.setup.MockMvcBuilders
                .standaloneSetup(disabledController)
                .build();

        standalone.perform(get("/open-banking/v3.1/pisp/consents/diagnostics"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("X-Payment-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Payment-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("PAYMENT_OBSERVABILITY_DISABLED"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validPispJwt(
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-pisp-148")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-148")))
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
                    4
            );
        }
    }
}
