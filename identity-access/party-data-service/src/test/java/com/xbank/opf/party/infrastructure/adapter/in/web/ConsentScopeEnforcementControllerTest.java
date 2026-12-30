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
import java.time.ZoneOffset;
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

@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeEnforcementControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeEnforcementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void returns200WithBalancesAndAuditReceiptWhenConsentScopeAndTokenAreValid() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-happy-01")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:accounts.read balances")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "thumbprint-abc")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "corr-happy-01"))
                .andExpect(jsonPath("$.Data.Balance").isArray())
                .andExpect(jsonPath("$.Meta.AuditId").isNotEmpty());
    }

    @Test
    void returns403AndAuditsWhenRequestedScopeExceedsGrantedConsentScope() throws Exception {
        Consent consent = consentService.createConsent("accounts", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-deny-01")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:accounts.read balances")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "thumbprint-abc")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_SCOPE_INSUFFICIENT"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());
    }

    @Test
    void returns403OnEnforceEndpointWhenConsentIsRevokedOrTokenConsentMismatched() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:accounts.read balances")
                                        .claim("consent_id", "c-different-consent")
                                        .claim("cnf", Map.of("x5t#S256", "thumbprint-abc")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TOKEN_CONSENT_MISMATCH"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());
    }

    @Test
    void returns200OnEnforceEndpointWithCollectionScopesAndClientBindingClaim() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("azp", "tpp-02")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", List.of("openfinance:accounts.read", "balances"))
                                        .claim("consent_id", consent.consentId())
                                        .claim("opf_client_binding", "DPOP"))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-FAPI-Interaction-ID"))
                .andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.requestedScope").value("balances"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());
    }

    @Test
    void returns404WhenAccountDoesNotExistAfterValidScopeEnforcement() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-MISSING/balances", consent.consentId())
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:accounts.read balances")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("jkt", "dpop-jkt-01")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void returns401WhenUnauthenticatedRequestHitsEnforceEndpoint() throws Exception {
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/c-any/enforce")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}"))
                .andExpect(status().isUnauthorized());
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
