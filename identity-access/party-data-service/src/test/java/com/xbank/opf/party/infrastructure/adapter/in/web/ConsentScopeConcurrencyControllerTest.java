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
 * WebMvc tests for OPF-139 optimistic CAS version enforcement (HTTP 409) and atomic revocation.
 */
@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeConcurrencyControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeConcurrencyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void returnsETagOnMatchingIfMatchAnd409OnStaleVersionAnd403AfterAtomicRevoke() throws Exception {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        // 1. Matching If-Match header returns 200 OK with ETag and Meta.ConsentVersion
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-139-match")
                        .header("If-Match", "\"1\"")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.Meta.ConsentVersion").value(1));

        // 2. Stale If-Match header returns 409 Conflict with auditHash and version details
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-139-stale-get")
                        .header("If-Match", "\"0\"")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.expectedVersion").value(0))
                .andExpect(jsonPath("$.actualVersion").value(1))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 3. Enforce endpoint with stale expectedVersion returns 409 Conflict
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", authorised.consentId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\",\"expectedVersion\":0}")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.expectedVersion").value(0))
                .andExpect(jsonPath("$.actualVersion").value(1));

        // 4. Malformed If-Match header fails closed with 403 Forbidden
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("If-Match", "not-a-version")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_VERSION_HEADER"));

        // 5. Atomic revoke endpoint transitions consent to REVOKED at version 2
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/revoke", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-139-revoke")
                        .header("If-Match", "W/\"1\"")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"2\""))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.consentVersion").value(2))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 6. Subsequent balance read fails closed with 403 CONSENT_REVOKED
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-139-post-revoke")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REVOKED"));
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validTppJwt(
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-139")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:accounts.read balances")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-139")))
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
        EnforceConsentScopeUseCase enforceConsentScopeUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryAispDataAdapter aispDataAdapter,
                InMemoryConsentScopeAuditAdapter auditAdapter
        ) {
            return new ConsentScopeEnforcementService(
                    consentRepository,
                    aispDataAdapter,
                    auditAdapter,
                    Clock.systemUTC()
            );
        }
    }
}
