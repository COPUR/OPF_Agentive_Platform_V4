package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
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
 * WebMvc and Spring Security filter-chain tests for OPF-147 observable failures,
 * W3C traceparent propagation, failure headers, and operational diagnostics endpoints.
 */
@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeObservabilityControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeObservabilityControllerTest {

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void propagatesTraceparentEmitsFailureHeadersAndServesOperationalDiagnostics() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());

        // 1. Authorised balance read preserves valid W3C traceparent
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-147-01")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"));

        // 2. Scope overreach emits 403 + failure category + retryable + traceparent + auditHash
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-147-02")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"payments\"}")
                        .with(validTppJwt(consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "SCOPE_VIOLATION"))
                .andExpect(header().string("X-Consent-Retryable", "false"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("CONSENT_SCOPE_INSUFFICIENT"))
                .andExpect(jsonPath("$.failureCategory").value("SCOPE_VIOLATION"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));

        // 3. Stale expectedVersion emits 409 + CONCURRENCY_CONFLICT + retryable=true
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-147-03")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\",\"expectedVersion\":0}")
                        .with(validTppJwt(consent.consentId())))
                .andExpect(status().isConflict())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "CONCURRENCY_CONFLICT"))
                .andExpect(header().string("X-Consent-Retryable", "true"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("CONSENT_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.failureCategory").value("CONCURRENCY_CONFLICT"))
                .andExpect(jsonPath("$.retryable").value(true))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));

        // 4. GET /diagnostics returns aggregated operational snapshot under security filter chain
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/diagnostics")
                        .header("X-FAPI-Interaction-ID", "ix-147-04")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Observability-Health", "HEALTHY"))
                .andExpect(jsonPath("$.auditChainVerified").value(true))
                .andExpect(jsonPath("$.totalRequests").value(3))
                .andExpect(jsonPath("$.grantedCount").value(1))
                .andExpect(jsonPath("$.deniedCount").value(2))
                .andExpect(jsonPath("$.conflictCount").value(1))
                .andExpect(jsonPath("$.recentFailures.length()").value(2));

        // 5. GET /{consentId}/diagnostics/failures?limit=2 returns bounded consent failure diagnostics
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/diagnostics/failures", consent.consentId())
                        .param("limit", "2")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.limit").value(2))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.failures[0].reasonCode").value("CONSENT_SCOPE_INSUFFICIENT"))
                .andExpect(jsonPath("$.failures[1].reasonCode").value("CONSENT_VERSION_CONFLICT"));

        // 6. Out-of-bounds limit fails closed with 400 Bad Request
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/diagnostics/failures", consent.consentId())
                        .param("limit", "999")
                        .with(validTppJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_DIAGNOSTIC_LIMIT"));

        // 7. Unauthenticated diagnostics request fails closed with 401 Unauthorized
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/diagnostics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WhenObservabilityKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentScopeEnforcementService disabled = new ConsentScopeEnforcementService(
                repo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                new InMemoryConsentScopeObservabilityAdapter(),
                Clock.systemUTC(),
                false,
                20,
                0.25d,
                4
        );
        ConsentScopeEnforcementController disabledController = new ConsentScopeEnforcementController(disabled);
        org.springframework.test.web.servlet.MockMvc standalone =
                org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(disabledController).build();

        standalone.perform(get("/open-banking/v3.1/aisp/consents/diagnostics"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("X-Consent-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Consent-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("CONSENT_OBSERVABILITY_DISABLED"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validTppJwt(
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-147")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:accounts.read accounts balances payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-147")))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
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
        InMemoryAispDataAdapter inMemoryAispDataAdapter() {
            return new InMemoryAispDataAdapter();
        }

        @Bean
        InMemoryConsentScopeAuditAdapter inMemoryConsentScopeAuditAdapter() {
            return new InMemoryConsentScopeAuditAdapter();
        }

        @Bean
        InMemoryConsentScopeObservabilityAdapter inMemoryConsentScopeObservabilityAdapter() {
            return new InMemoryConsentScopeObservabilityAdapter();
        }

        @Bean
        EnforceConsentScopeUseCase enforceConsentScopeUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryAispDataAdapter aispDataAdapter,
                InMemoryConsentScopeAuditAdapter auditAdapter,
                InMemoryConsentScopeObservabilityAdapter observabilityAdapter
        ) {
            return new ConsentScopeEnforcementService(
                    consentRepository,
                    aispDataAdapter,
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
