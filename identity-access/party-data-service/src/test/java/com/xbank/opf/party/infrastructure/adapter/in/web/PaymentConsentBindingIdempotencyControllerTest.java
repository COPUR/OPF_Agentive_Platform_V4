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
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentIdempotencyAdapter;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * WebMvc and Spring Security filter-chain tests for OPF-151 payment initiation consent binding idempotency,
 * replay headers, payload conflicts, client/consent-isolated lookup, and kill switch.
 */
@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentConsentBindingIdempotencyControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentConsentBindingIdempotencyControllerTest {

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void enforcesPaymentIdempotentReplayConflictIsolationAndLookupThroughSecurityChain() throws Exception {
        Consent c1 = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());
        Consent c2 = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        String body = "{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":150.00,\"currency\":\"AED\"}";

        // 1. Initial payment initiation -> 201 Created, X-Idempotent-Replay: false, X-Idempotency-Key echoed
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", c1.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-151-web-1")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-151-web-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validTppJwt("tpp-151-a", c1.consentId())))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().string("X-Idempotency-Key", "idem-151-web-1"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.idempotencyKey").value("idem-151-web-1"));

        // 2. Identical retry -> 200 OK, X-Idempotent-Replay: true
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", c1.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-151-web-2")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-151-web-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validTppJwt("tpp-151-a", c1.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(header().string("X-Idempotency-Key", "idem-151-web-1"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 3. Conflicting payload on same key -> 409 Conflict IDEMPOTENCY_PAYLOAD_CONFLICT
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", c1.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-151-web-3")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-151-web-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":199.00,\"currency\":\"AED\"}")
                        .with(validTppJwt("tpp-151-a", c1.consentId())))
                .andExpect(status().isConflict())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "IDEMPOTENCY_CONFLICT"))
                .andExpect(header().string("X-Payment-Retryable", "false"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_CONFLICT"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));

        // 4. Malformed Idempotency-Key -> 403 Forbidden INVALID_IDEMPOTENCY_KEY
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", c1.consentId())
                        .header("Idempotency-Key", "invalid key with spaces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validTppJwt("tpp-151-a", c1.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        // 5. Owner lookup -> 200 OK with replayCount == 1
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/idempotency/{key}",
                        c1.consentId(), "idem-151-web-1")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-151-a", c1.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Key", "idem-151-web-1"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.idempotencyKey").value("idem-151-web-1"))
                .andExpect(jsonPath("$.consentId").value(c1.consentId()))
                .andExpect(jsonPath("$.replayCount").value(1));

        // 6. Cross-client lookup -> 404 Not Found with traceparent preserved
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/idempotency/{key}",
                        c1.consentId(), "idem-151-web-1")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-151-b", c1.consentId())))
                .andExpect(status().isNotFound())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_RECORD_NOT_FOUND"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));

        // 7. Same client with token bound to c2 -> 403 Forbidden CONSENT_TOKEN_MISMATCH
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/idempotency/{key}",
                        c1.consentId(), "idem-151-web-1")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-151-a", c2.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "AUTH_FAILURE"))
                .andExpect(jsonPath("$.code").value("CONSENT_TOKEN_MISMATCH"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));

        // 8. Unauthenticated lookup -> 401 Unauthorized
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/idempotency/{key}",
                        c1.consentId(), "idem-151-web-1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WithTraceparentWhenPaymentIdempotencyKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentManagementService cm = new ConsentManagementService(repo, 60L);
        Consent consent = cm.authorizeConsent(cm.createConsent("payments", Duration.ofHours(1)).consentId());
        PaymentInitiationConsentBindingService disabled = new PaymentInitiationConsentBindingService(
                repo,
                new InMemoryPaymentInitiationBindingAdapter(),
                new InMemoryPaymentConsentBindingAuditAdapter(),
                new InMemoryPaymentBindingObservabilityAdapter(),
                new InMemoryPaymentIdempotencyAdapter(64),
                Clock.systemUTC(),
                true,
                20,
                0.25d,
                4,
                false,
                Duration.ofHours(1)
        );
        PaymentInitiationBindingController controller = new PaymentInitiationBindingController(disabled);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(controller).build();

        standalone.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/idempotency/{key}",
                        consent.consentId(), "idem-any")
                        .header("traceparent", TRACEPARENT))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Payment-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("PAYMENT_IDEMPOTENCY_DISABLED"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validTppJwt(
            String clientId,
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", clientId)
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:payments.write payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-151")))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:payments.write"),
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
        InMemoryPaymentIdempotencyAdapter inMemoryPaymentIdempotencyAdapter() {
            return new InMemoryPaymentIdempotencyAdapter(64);
        }

        @Bean
        BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryPaymentInitiationBindingAdapter bindingAdapter,
                InMemoryPaymentConsentBindingAuditAdapter auditAdapter,
                InMemoryPaymentBindingObservabilityAdapter observabilityAdapter,
                InMemoryPaymentIdempotencyAdapter idempotencyAdapter
        ) {
            return new PaymentInitiationConsentBindingService(
                    consentRepository,
                    bindingAdapter,
                    auditAdapter,
                    observabilityAdapter,
                    idempotencyAdapter,
                    Clock.systemUTC(),
                    true,
                    20,
                    0.80d,
                    4,
                    true,
                    Duration.ofHours(1)
            );
        }
    }
}
