package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.hamcrest.Matchers.equalTo;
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
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeEnforcementIdempotencyControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeEnforcementIdempotencyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void enforcesIdempotentReplayAnd409ConflictOnEnforceAndBalancesEndpoints() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        JwtRequestPostProcessor token = validAispJwt("tpp-web-130", consent.consentId(), "openfinance:accounts.read accounts balances");

        // 1. Initial idempotent enforceScope -> 200 OK, X-Idempotent-Replay: false
        MvcResult firstEnforce = mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("Idempotency-Key", "web-idem-enforce-1")
                        .header("X-FAPI-Interaction-ID", "corr-web-130-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "corr-web-130-1"))
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().string("X-Idempotency-Key", "web-idem-enforce-1"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.idempotencyKey").value("web-idem-enforce-1"))
                .andExpect(jsonPath("$.decisionId").isNotEmpty())
                .andExpect(jsonPath("$.originalAuditId").isNotEmpty())
                .andReturn();

        String firstBody = firstEnforce.getResponse().getContentAsString();
        String decisionId = extractJsonString(firstBody, "decisionId");
        String originalAuditId = extractJsonString(firstBody, "originalAuditId");

        // 2. Identical retry (normalized scope casing) -> 200 OK, X-Idempotent-Replay: true, same decisionId & originalAuditId
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("Idempotency-Key", "web-idem-enforce-1")
                        .header("X-FAPI-Interaction-ID", "corr-web-130-retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\" BALANCES \"}")
                        .with(token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(header().string("X-Idempotency-Key", "web-idem-enforce-1"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.decisionId", equalTo(decisionId)))
                .andExpect(jsonPath("$.originalAuditId", equalTo(originalAuditId)));

        // 3. Same key with different requestedScope -> 409 Conflict, audited
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("Idempotency-Key", "web-idem-enforce-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\"}")
                        .with(token))
                .andExpect(status().isConflict())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_CONFLICT"))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 4. Balances endpoint with Idempotency-Key: initial + replay + conflict
        MvcResult firstBal = mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("Idempotency-Key", "web-idem-bal-1")
                        .with(token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(header().string("X-Idempotency-Key", "web-idem-bal-1"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.Data.Balance").isArray())
                .andExpect(jsonPath("$.Meta.IdempotentReplay").value(false))
                .andExpect(jsonPath("$.Meta.DecisionId").isNotEmpty())
                .andReturn();

        String balDecisionId = extractJsonString(firstBal.getResponse().getContentAsString(), "DecisionId");

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("Idempotency-Key", "web-idem-bal-1")
                        .with(token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(header().string("X-Idempotency-Key", "web-idem-bal-1"))
                .andExpect(jsonPath("$.Meta.IdempotentReplay").value(true))
                .andExpect(jsonPath("$.Meta.DecisionId", equalTo(balDecisionId)));

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-002/balances", consent.consentId())
                        .header("Idempotency-Key", "web-idem-bal-1")
                        .with(token))
                .andExpect(status().isConflict())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_CONFLICT"));

        // 5. Verify hash-chained audit trail records all 6 transitions cleanly
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", consent.consentId())
                        .with(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(6));
    }

    @Test
    void rejectsOutOfScopeBlankIdempotencyKeyRevokedConsentAndUnauthenticatedRequestsFailClosed() throws Exception {
        Consent narrowConsent = consentService.createConsent("accounts", Duration.ofHours(1));
        consentService.authorizeConsent(narrowConsent.consentId());
        JwtRequestPostProcessor token = validAispJwt("tpp-web-130-neg", narrowConsent.consentId(), "openfinance:accounts.read accounts balances");

        // Out-of-scope with Idempotency-Key -> 403 Forbidden + auditHash
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", narrowConsent.consentId())
                        .header("Idempotency-Key", "web-idem-deny-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(token))
                .andExpect(status().isForbidden())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("CONSENT_SCOPE_INSUFFICIENT"))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // Blank Idempotency-Key header -> 403 INVALID_IDEMPOTENCY_KEY
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", narrowConsent.consentId())
                        .header("Idempotency-Key", "   ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\"}")
                        .with(token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        // Grant first, then revoke consent, then retry with same Idempotency-Key -> 403 CONSENT_REVOKED
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", narrowConsent.consentId())
                        .header("Idempotency-Key", "web-idem-revoke-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\"}")
                        .with(token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "false"));

        consentService.revokeConsent(narrowConsent.consentId());

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", narrowConsent.consentId())
                        .header("Idempotency-Key", "web-idem-revoke-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\"}")
                        .with(token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REVOKED"));

        // Unauthenticated -> 401 Unauthorized
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", narrowConsent.consentId())
                        .header("Idempotency-Key", "web-idem-unauth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts\"}"))
                .andExpect(status().isUnauthorized());
    }

    private static JwtRequestPostProcessor validAispJwt(String clientId, String consentId, String scope) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", clientId)
                        .claim("identity_type", "TPP")
                        .claim("scope", scope)
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-130")))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                        new SimpleGrantedAuthority("IDENTITY_TPP"));
    }

    private static String extractJsonString(String json, String fieldName) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(fieldName) + "\":\"([^\"]+)\"").matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("Field not found in JSON response: " + fieldName + " in " + json);
        }
        return matcher.group(1);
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
        InMemoryConsentScopeIdempotencyAdapter inMemoryConsentScopeIdempotencyAdapter() {
            return new InMemoryConsentScopeIdempotencyAdapter();
        }

        @Bean
        EnforceConsentScopeUseCase enforceConsentScopeUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryAispDataAdapter aispDataAdapter,
                InMemoryConsentScopeAuditAdapter auditAdapter,
                InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter
        ) {
            return new ConsentScopeEnforcementService(
                    consentRepository,
                    aispDataAdapter,
                    auditAdapter,
                    idempotencyAdapter,
                    Clock.systemUTC()
            );
        }
    }
}
