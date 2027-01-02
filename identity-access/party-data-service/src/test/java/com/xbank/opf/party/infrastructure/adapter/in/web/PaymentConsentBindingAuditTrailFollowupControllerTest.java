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
import org.junit.jupiter.api.Assertions;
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
 * WebMvc and Spring Security filter-chain tests for OPF-153 payment consent binding audit trail
 * filtering, cursor pagination, cryptographic verify endpoint, and query kill switch.
 */
@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentConsentBindingAuditTrailFollowupControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentConsentBindingAuditTrailFollowupControllerTest {

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void supportsFilteredBoundedPaymentAuditTrailAndVerifyEndpointThroughSecurityChain() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        String body = "{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":210.00,\"currency\":\"AED\"}";

        // 1 GRANTED + 2 IDEMPOTENT_REPLAY + 1 DENIED
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-153-w1")
                        .header("X-FAPI-Interaction-ID", "ix-153-w1")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-153-w1")
                        .header("X-FAPI-Interaction-ID", "ix-153-w2")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-153-w1")
                        .header("X-FAPI-Interaction-ID", "ix-153-w3")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-153-w-deny")
                        .header("X-FAPI-Interaction-ID", "ix-153-w4")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isForbidden());

        // 1. Filtered bounded query: outcome=IDEMPOTENT_REPLAY&limit=1
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("outcome", "IDEMPOTENT_REPLAY")
                        .param("limit", "1")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(header().string("X-Audit-Chain-Verified", "true"))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.totalMatching").value(2))
                .andExpect(jsonPath("$.truncated").value(true))
                .andExpect(jsonPath("$.entries[0].interactionId").value("ix-153-w2"));

        // 2. Filtered by interactionId=ix-153-w4 -> returns DENIED entry
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("interactionId", "ix-153-w4")
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.entries[0].outcome").value("DENIED"))
                .andExpect(jsonPath("$.entries[0].reasonCode").value("CONSENT_ALREADY_CONSUMED"));

        // 3. Invalid outcome or out-of-bounds limit -> 400 Bad Request
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("outcome", "BOGUS_OUTCOME")
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"));

        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("limit", "999")
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Payment-Failure-Category", "VALIDATION_FAILURE"));

        // 4. Cryptographic verification endpoint -> 200 OK
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail/verify", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .with(validPispJwt("tpp-153-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(header().string("X-Audit-Chain-Verified", "true"))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.consentEntryCount").value(4))
                .andExpect(jsonPath("$.grantedCount").value(1))
                .andExpect(jsonPath("$.idempotentReplayCount").value(2))
                .andExpect(jsonPath("$.deniedCount").value(1));

        // 5. Unauthenticated verify fails closed -> 401
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail/verify", consent.consentId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WithTraceparentWhenPaymentAuditQueryKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentManagementService cm = new ConsentManagementService(repo, 60L);
        Consent consent = cm.authorizeConsent(cm.createConsent("payments", Duration.ofHours(1)).consentId());
        PaymentInitiationConsentBindingService disabled = new PaymentInitiationConsentBindingService(
                repo,
                new InMemoryPaymentInitiationBindingAdapter(),
                new InMemoryPaymentConsentBindingAuditAdapter(64),
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.systemUTC(),
                true,
                20,
                0.25d,
                4,
                false,
                20
        );
        PaymentInitiationBindingController controller = new PaymentInitiationBindingController(disabled);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(controller).build();

        standalone.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail/verify", consent.consentId())
                        .header("traceparent", TRACEPARENT))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Payment-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Payment-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("PAYMENT_AUDIT_QUERY_DISABLED"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));

        PaymentInitiationBindingController.AuditTrailResponse legacy =
                new PaymentInitiationBindingController.AuditTrailResponse(consent.consentId(), true, 0, List.of());
        Assertions.assertEquals(0, legacy.totalMatching());
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validPispJwt(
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
                        .claim("scope", "openfinance:payments payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-153")))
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
            return new InMemoryPaymentConsentBindingAuditAdapter(64);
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
                    true,
                    20
            );
        }
    }
}
