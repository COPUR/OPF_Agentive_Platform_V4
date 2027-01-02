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
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * WebMvc and Spring Security filter-chain tests for OPF-149 consent scope enforcement idempotency,
 * replay headers, payload conflict responses, client-isolated record lookup, and kill switch.
 */
@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeIdempotencyControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeIdempotencyControllerTest {

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void enforcesIdempotentReplayConflictIsolationAndLookupThroughSecurityChain() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());

        // 1. Initial balance read with Idempotency-Key -> 200 OK, X-Idempotent-Replay: false
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-149-web-1")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-web-bal-1")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().string("X-Idempotency-Key", "idem-web-bal-1"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(jsonPath("$.Meta.IdempotentReplay").value(false))
                .andExpect(jsonPath("$.Meta.IdempotencyKey").value("idem-web-bal-1"))
                .andExpect(jsonPath("$.Meta.OriginalAuditId").isNotEmpty());

        // 2. Identical retry -> 200 OK, X-Idempotent-Replay: true
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-149-web-2")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-web-bal-1")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(header().string("X-Idempotency-Key", "idem-web-bal-1"))
                .andExpect(jsonPath("$.Meta.IdempotentReplay").value(true));

        // 3. Initial POST /enforce + identical retry
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-149-web-3")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-web-enf-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\",\"expectedVersion\":1}")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().string("X-Idempotency-Key", "idem-web-enf-1"))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.idempotencyKey").value("idem-web-enf-1"));

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-149-web-4")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-web-enf-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\",\"expectedVersion\":1}")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 4. Conflicting payload on same key -> 409 Conflict IDEMPOTENCY_PAYLOAD_CONFLICT
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-149-web-5")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "idem-web-enf-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\",\"expectedVersion\":1}")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isConflict())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "IDEMPOTENCY_CONFLICT"))
                .andExpect(header().string("X-Consent-Retryable", "false"))
                .andExpect(header().string("X-Idempotency-Key", "idem-web-enf-1"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_CONFLICT"))
                .andExpect(jsonPath("$.idempotencyKey").value("idem-web-enf-1"))
                .andExpect(jsonPath("$.failureCategory").value("IDEMPOTENCY_CONFLICT"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));

        // 5. Malformed Idempotency-Key -> 403 Forbidden INVALID_IDEMPOTENCY_KEY
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("Idempotency-Key", "invalid key with spaces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        // 6. Client-isolated GET /{consentId}/idempotency/{idempotencyKey} -> 200 for owner, 404 for other TPP
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/idempotency/{key}",
                        consent.consentId(), "idem-web-enf-1")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Key", "idem-web-enf-1"))
                .andExpect(jsonPath("$.idempotencyKey").value("idem-web-enf-1"))
                .andExpect(jsonPath("$.operation").value("ENFORCE_SCOPE"))
                .andExpect(jsonPath("$.replayCount").value(1));

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/idempotency/{key}",
                        consent.consentId(), "idem-web-enf-1")
                        .with(validTppJwt("tpp-149-b", consent.consentId())))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Consent-Failure-Category", "RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_RECORD_NOT_FOUND"));

        // 7. Atomic revoke + idempotent retry -> 200 OK with version 2 and X-Idempotent-Replay: true
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/revoke", consent.consentId())
                        .header("If-Match", "\"1\"")
                        .header("Idempotency-Key", "idem-web-rev-1")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"2\""))
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.consentVersion").value(2))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/revoke", consent.consentId())
                        .header("If-Match", "\"1\"")
                        .header("Idempotency-Key", "idem-web-rev-1")
                        .with(validTppJwt("tpp-149-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"2\""))
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.consentVersion").value(2))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 8. Unauthenticated lookup fails closed with 401 Unauthorized
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/idempotency/{key}",
                        consent.consentId(), "idem-web-enf-1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WhenIdempotencyKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentManagementService cm = new ConsentManagementService(repo, 60L);
        Consent consent = cm.authorizeConsent(cm.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentScopeEnforcementService disabled = new ConsentScopeEnforcementService(
                repo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.systemUTC(),
                true,
                20,
                0.25d,
                4,
                false,
                Duration.ofHours(1),
                false
        );
        ConsentScopeEnforcementController controller = new ConsentScopeEnforcementController(disabled);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(controller).build();

        standalone.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/idempotency/{key}",
                        consent.consentId(), "idem-any"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("X-Consent-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Consent-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("CONSENT_IDEMPOTENCY_DISABLED"));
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
                        .claim("scope", "openfinance:accounts.read accounts balances")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-149")))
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
        InMemoryConsentScopeIdempotencyAdapter inMemoryConsentScopeIdempotencyAdapter() {
            return new InMemoryConsentScopeIdempotencyAdapter(64);
        }

        @Bean
        EnforceConsentScopeUseCase enforceConsentScopeUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryAispDataAdapter aispDataAdapter,
                InMemoryConsentScopeAuditAdapter auditAdapter,
                InMemoryConsentScopeObservabilityAdapter observabilityAdapter,
                InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter
        ) {
            return new ConsentScopeEnforcementService(
                    consentRepository,
                    aispDataAdapter,
                    auditAdapter,
                    observabilityAdapter,
                    idempotencyAdapter,
                    Clock.systemUTC(),
                    true,
                    20,
                    0.80d,
                    4,
                    true,
                    Duration.ofHours(1),
                    false
            );
        }
    }
}
