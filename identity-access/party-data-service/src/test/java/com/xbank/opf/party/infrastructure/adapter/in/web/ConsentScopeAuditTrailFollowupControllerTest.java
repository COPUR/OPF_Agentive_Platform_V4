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
 * WebMvc and Spring Security filter-chain tests for OPF-152 consent scope audit trail filtering,
 * cursor pagination, cryptographic chain verification endpoint, and query kill switch.
 */
@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeAuditTrailFollowupControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeAuditTrailFollowupControllerTest {

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void supportsFilteredBoundedAuditTrailAndCryptographicVerifyEndpointThroughSecurityChain() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());

        // Generate 2 GRANTED entries and 1 DENIED entry
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-152-w1")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-152-w2")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\"}")
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isOk());

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-152-w3")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"payments\"}")
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isForbidden());

        // 1. Filtered bounded query: outcome=GRANTED&limit=1
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("outcome", "GRANTED")
                        .param("limit", "1")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(header().string("X-Audit-Chain-Verified", "true"))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.totalMatching").value(2))
                .andExpect(jsonPath("$.truncated").value(true))
                .andExpect(jsonPath("$.entries[0].interactionId").value("ix-152-w1"));

        // 2. Filtered by interactionId=ix-152-w3 -> returns the DENIED entry
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("interactionId", "ix-152-w3")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.entries[0].outcome").value("DENIED"))
                .andExpect(jsonPath("$.entries[0].reasonCode").value("CONSENT_SCOPE_INSUFFICIENT"));

        // 3. Invalid outcome filter or out-of-bounds limit -> 400 Bad Request
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("outcome", "UNKNOWN_OUTCOME")
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"));

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", consent.consentId())
                        .param("limit", "999")
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"));

        // 4. Cryptographic verification endpoint -> 200 OK with full chain summary & headers
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail/verify", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-152-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(header().string("X-Audit-Chain-Verified", "true"))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.consentEntryCount").value(3))
                .andExpect(jsonPath("$.grantedCount").value(2))
                .andExpect(jsonPath("$.deniedCount").value(1));

        // 5. Unauthenticated verify fails closed -> 401 Unauthorized
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail/verify", consent.consentId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WithTraceparentWhenAuditQueryKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentManagementService cm = new ConsentManagementService(repo, 60L);
        Consent consent = cm.authorizeConsent(cm.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentScopeEnforcementService disabled = new ConsentScopeEnforcementService(
                repo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(64),
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.systemUTC(),
                true,
                20,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                false,
                20
        );
        ConsentScopeEnforcementController controller = new ConsentScopeEnforcementController(disabled);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(controller).build();

        standalone.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail/verify", consent.consentId())
                        .header("traceparent", TRACEPARENT))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Consent-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("CONSENT_AUDIT_QUERY_DISABLED"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(jsonPath("$.traceparent").value(TRACEPARENT));

        ConsentScopeEnforcementController.AuditTrailResponse legacyResponse =
                new ConsentScopeEnforcementController.AuditTrailResponse(consent.consentId(), true, 0, List.of());
        org.junit.jupiter.api.Assertions.assertEquals(0, legacyResponse.totalMatching());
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
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-152")))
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
            return new InMemoryConsentScopeAuditAdapter(64);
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
                    false,
                    true,
                    20
            );
        }
    }
}
