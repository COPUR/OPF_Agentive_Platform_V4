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
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentRecoveryPolicy;
import com.xbank.opf.party.domain.model.TransientDownstreamFailureException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
 * WebMvc tests for OPF-145 transient downstream recovery (HTTP 200 after retry),
 * fail-closed HTTP 503 with Retry-After on exhausted retries or open circuit,
 * HTTP 403 security precedence, and authenticated recovery-status inspection.
 */
@WebMvcTest(ConsentScopeEnforcementController.class)
@Import({ApiSecurityConfig.class, ConsentScopeRecoveryControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class ConsentScopeRecoveryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Autowired
    private FaultToggle faultToggle;

    @Test
    void recoversTransientFailureWith200FailsClosedWith503AndRetryAfterAndExposesRecoveryStatus() throws Exception {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        // 1. Transient failure (1 repo failure + 1 AISP failure) recovers transparently with HTTP 200
        faultToggle.repoTransientFailures.set(1);
        faultToggle.aispTransientFailures.set(1);
        faultToggle.aispAlwaysDown.set(false);
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-145-01")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.Data.Balance").isArray())
                .andExpect(jsonPath("$.Meta.ConsentVersion").value(1));

        // 2. Persistent AISP outage fails closed with HTTP 503, Retry-After header, and auditHash
        faultToggle.aispAlwaysDown.set(true);
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-145-02")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("DOWNSTREAM_RECOVERY_EXHAUSTED"))
                .andExpect(jsonPath("$.dependency").value("AISP_DATA_PORT"))
                .andExpect(jsonPath("$.circuitState").value("OPEN"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(30))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 3. Subsequent request while circuit is OPEN fast-fails with HTTP 503 CIRCUIT_BREAKER_OPEN
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/OPF-ACC-001/balances", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-145-03")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("CIRCUIT_BREAKER_OPEN"))
                .andExpect(jsonPath("$.attemptsExecuted").value(0));

        // 4. Out-of-policy request still fails closed with HTTP 403 (security takes precedence over 503)
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", authorised.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-145-04")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"payments\"}")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_SCOPE_INSUFFICIENT"));

        // 5. Recovery status endpoint reports dependency circuit states under AISP auth
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/recovery-status")
                        .header("X-FAPI-Interaction-ID", "ix-145-05")
                        .with(validTppJwt(authorised.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "ix-145-05"))
                .andExpect(jsonPath("$.allClosed").value(false))
                .andExpect(jsonPath("$.dependencies.length()").value(3));

        faultToggle.aispAlwaysDown.set(false);
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor validTppJwt(
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-145")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:accounts.read balances payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-145")))
                .authorities(
                        new SimpleGrantedAuthority("SCOPE_openfinance:accounts.read"),
                        new SimpleGrantedAuthority("IDENTITY_TPP"));
    }

    static class FaultToggle {
        final AtomicInteger repoTransientFailures = new AtomicInteger(0);
        final AtomicInteger aispTransientFailures = new AtomicInteger(0);
        final AtomicBoolean aispAlwaysDown = new AtomicBoolean(false);
    }

    @TestConfiguration
    static class TestBeansConfig {
        @Bean
        FaultToggle faultToggle() {
            return new FaultToggle();
        }

        @Bean
        InMemoryConsentRepository backingConsentRepository() {
            return new InMemoryConsentRepository();
        }

        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repo) {
            return new ConsentManagementService(repo, 60L);
        }

        @Bean
        InMemoryAispDataAdapter backingAispDataAdapter() {
            return new InMemoryAispDataAdapter();
        }

        @Bean
        InMemoryConsentScopeAuditAdapter backingAuditAdapter() {
            return new InMemoryConsentScopeAuditAdapter();
        }

        @Bean
        EnforceConsentScopeUseCase enforceConsentScopeUseCase(
                InMemoryConsentRepository backingRepo,
                InMemoryAispDataAdapter backingAisp,
                InMemoryConsentScopeAuditAdapter auditAdapter,
                FaultToggle toggle
        ) {
            ConsentRepositoryPort flakyRepo = new ConsentRepositoryPort() {
                @Override
                public Consent save(Consent consent) {
                    return backingRepo.save(consent);
                }

                @Override
                public Optional<Consent> findById(String consentId) {
                    if (toggle.repoTransientFailures.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                        throw new TransientDownstreamFailureException("CONSENT_REPOSITORY", "transient repo");
                    }
                    return backingRepo.findById(consentId);
                }

                @Override
                public boolean compareAndSet(Consent updated, long expectedVersion) {
                    return backingRepo.compareAndSet(updated, expectedVersion);
                }
            };

            AispDataPort flakyAisp = new AispDataPort() {
                @Override
                public List<AispAccount> findAccounts(int limit) {
                    return backingAisp.findAccounts(limit);
                }

                @Override
                public Optional<AispAccount> findAccountById(String accountId) {
                    return backingAisp.findAccountById(accountId);
                }

                @Override
                public List<AispBalance> findBalances(String accountId, int limit) {
                    if (toggle.aispAlwaysDown.get()
                            || toggle.aispTransientFailures.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                        throw new TransientDownstreamFailureException("AISP_DATA_PORT", "transient aisp");
                    }
                    return backingAisp.findBalances(accountId, limit);
                }

                @Override
                public List<AispTransaction> findTransactions(String accountId, int limit) {
                    return backingAisp.findTransactions(accountId, limit);
                }
            };

            return new ConsentScopeEnforcementService(
                    flakyRepo,
                    flakyAisp,
                    auditAdapter,
                    Clock.systemUTC(),
                    new ConsentRecoveryPolicy(2, 1, Duration.ofSeconds(30), 1)
            );
        }
    }
}
