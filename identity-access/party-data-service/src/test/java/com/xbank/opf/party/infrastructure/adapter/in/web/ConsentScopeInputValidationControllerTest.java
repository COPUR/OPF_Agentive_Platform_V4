package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * OPF-137 WebMvc input validation tests for {@link ConsentScopeEnforcementController}.
 */
@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeInputValidationControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeInputValidationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void returns400WithStandardEnvelopeForMalformedInteractionHeaderJsonPayloadAccountIdAndScopeSyntax() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        // 1. Malformed X-FAPI-Interaction-ID header (illegal whitespace/injection chars) -> 400 INVALID_INTERACTION_ID
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "bad header;drop")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(validJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INTERACTION_ID"));

        // 2. Malformed JSON request payload -> 400 INVALID_REQUEST_PAYLOAD
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-137-bad-json")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-valid-json")
                        .with(validJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_PAYLOAD"));

        // 3. Duplicate scope tokens -> 400 DUPLICATE_SCOPE_TOKEN with audit hash
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-137-dup-scope")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances BALANCES\"}")
                        .with(validJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SCOPE_TOKEN"))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 4. Malformed accountId on balance read -> 400 INVALID_ACCOUNT_ID with audit hash
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances",
                        consent.consentId(), "bad$account")
                        .header("X-FAPI-Interaction-ID", "corr-137-bad-acc")
                        .with(validJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ACCOUNT_ID"))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 5. Malformed consentId on audit-trail query -> 400 INVALID_CONSENT_ID
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", "bad$consent")
                        .header("X-FAPI-Interaction-ID", "corr-137-bad-audit-cid")
                        .with(validJwt(consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONSENT_ID"));

        // 6. Valid multi-scope request succeeds -> 200 OK
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-137-multi-ok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"accounts balances\"}")
                        .with(validJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("GRANTED"))
                .andExpect(jsonPath("$.requestedScope").value("accounts balances"));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor validJwt(String consentId) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-137")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:accounts.read accounts balances")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-137")))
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
