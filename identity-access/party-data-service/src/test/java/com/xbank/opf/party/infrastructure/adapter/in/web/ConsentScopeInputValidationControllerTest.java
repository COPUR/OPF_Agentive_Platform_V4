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
import com.xbank.opf.party.domain.model.ConsentInputValidationPolicy;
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
 * WebMvc and Spring Security filter-chain tests for OPF-154 input validation across consent scope
 * enforcement, malformed JSON/query parameter handling, preflight validation endpoint, and kill switch.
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

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void validatesPreflightRejectsMalformedInputsJsonAndQueryParamsThroughSecurityChain() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());

        // 1. Valid preflight input validation -> 200 OK + X-Input-Validation-Status: VALID + audit hash
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/validate-input", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "ix-154-web-1")
                        .header("traceparent", TRACEPARENT)
                        .header("If-Match", "\"1\"")
                        .header("Idempotency-Key", "idem-154-web-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operation\":\"ENFORCE_SCOPE\",\"requestedScope\":\"balances, accounts\"}")
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Input-Validation-Status", "VALID"))
                .andExpect(header().string("X-FAPI-Interaction-ID", "ix-154-web-1"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.normalizedScope").value("accounts balances"))
                .andExpect(jsonPath("$.primaryReasonCode").value("INPUT_VALID"))
                .andExpect(jsonPath("$.violationCount").value(0));

        // 2. Invalid preflight payload aggregates multiple field violations -> 400 Bad Request
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/validate-input", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "bad interaction id!")
                        .header("traceparent", TRACEPARENT)
                        .header("Idempotency-Key", "bad key!")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operation\":\"ENFORCE_SCOPE\",\"requestedScope\":\"balances balances\",\"expectedVersion\":-2}")
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Input-Validation-Status", "INVALID"))
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().string("X-Consent-Retryable", "false"))
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.violationCount").value(4))
                .andExpect(jsonPath("$.primaryReasonCode").value("INVALID_SCOPE_REQUEST"));

        // 3. Malformed JSON payload on POST /enforce -> 400 MALFORMED_REQUEST_PAYLOAD with VALIDATION_FAILURE + traceparent
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\",\"expectedVersion\":\"not-a-number\"}")
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().string("X-Consent-Retryable", "false"))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST_PAYLOAD"))
                .andExpect(jsonPath("$.failureCategory").value("VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));

        // 4. Negative expectedVersion in JSON body -> 403 INVALID_EXPECTED_VERSION
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\",\"expectedVersion\":-5}")
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("INVALID_EXPECTED_VERSION"));

        // 5. Malformed accountId on GET /balances -> 403 INVALID_ACCOUNT_ID
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances",
                        consent.consentId(), "ACC$BAD")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("INVALID_ACCOUNT_ID"));

        // 6. Malformed X-FAPI-Interaction-ID -> 403 INVALID_INTERACTION_ID (and not reflected!)
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/enforce", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "Bearer eyJmalicious")
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedScope\":\"balances\"}")
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("X-FAPI-Interaction-ID"))
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_INTERACTION_ID"));

        // 7. Non-integer query parameter on GET /{consentId}/diagnostics/failures -> 400 INVALID_QUERY_PARAMETER
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/diagnostics/failures", consent.consentId())
                        .param("limit", "not-an-int")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_QUERY_PARAMETER"));

        // 8. Malformed consentId on GET /{consentId}/audit-trail -> 400 INVALID_CONSENT_ID
        mockMvc.perform(get("/open-banking/v3.1/aisp/consents/{consentId}/audit-trail", "bad$consent")
                        .header("traceparent", TRACEPARENT)
                        .with(validTppJwt("tpp-154-a", consent.consentId())))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "VALIDATION_FAILURE"))
                .andExpect(jsonPath("$.code").value("INVALID_CONSENT_ID"));

        // 9. Unauthenticated preflight fails closed with 401 Unauthorized
        mockMvc.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/validate-input", consent.consentId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operation\":\"ENFORCE_SCOPE\",\"requestedScope\":\"balances\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returns503WhenInputValidationKillSwitchIsDisabled() throws Exception {
        InMemoryConsentRepository repo = new InMemoryConsentRepository();
        ConsentManagementService cm = new ConsentManagementService(repo, 60L);
        Consent consent = cm.authorizeConsent(cm.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentInputValidationPolicy disabledPolicy = new ConsentInputValidationPolicy(
                false, 128, 128, 128, 256, 9, 128, true, false);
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
                true,
                Duration.ofHours(1),
                false,
                disabledPolicy
        );
        ConsentScopeEnforcementController controller = new ConsentScopeEnforcementController(disabled);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(controller).build();

        standalone.perform(post("/open-banking/v3.1/aisp/consents/{consentId}/validate-input", consent.consentId())
                        .header("traceparent", TRACEPARENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operation\":\"ENFORCE_SCOPE\",\"requestedScope\":\"balances\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("traceparent", TRACEPARENT))
                .andExpect(header().string("X-Consent-Failure-Category", "SYSTEM_FAILURE"))
                .andExpect(header().string("X-Consent-Retryable", "true"))
                .andExpect(jsonPath("$.code").value("CONSENT_INPUT_VALIDATION_DISABLED"));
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
                        .claim("cnf", Map.of("x5t#S256", "thumbprint-154")))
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
                    false,
                    ConsentInputValidationPolicy.defaults()
            );
        }
    }
}
