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
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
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
 * WebMvc security and HTTP contract tests for OPF-136 payment initiation consent binding audit trail.
 */
@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentConsentBindingAuditControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentConsentBindingAuditControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void exposesHashChainedAuditHeadersAndVerifiedAuditTrailEndpointAcrossGrantedReplayAndDeniedTransitions() throws Exception {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        String payload = """
                {
                  "creditorAccount": "AE070331234567890123456",
                  "amount": 275.00,
                  "currency": "AED"
                }
                """;

        // 1. Initial binding -> 201 Created with X-Audit-Chain-Hash, auditSequence, auditHash
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-136-http-1")
                        .header("X-FAPI-Interaction-ID", "corr-136-http-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.auditSequence").isNumber())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 2. Idempotent retry -> 200 OK with X-Audit-Chain-Hash
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-136-http-1")
                        .header("X-FAPI-Interaction-ID", "corr-136-http-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 3. Replayed single-use consent -> 403 Forbidden with auditHash and X-Audit-Chain-Hash
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-136-http-2")
                        .header("X-FAPI-Interaction-ID", "corr-136-http-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isForbidden())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.code").value("CONSENT_ALREADY_CONSUMED"))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andExpect(jsonPath("$.auditHash").isNotEmpty());

        // 4. Query verified hash-chained audit trail for the consent
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .header("X-FAPI-Interaction-ID", "corr-136-audit-all")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "corr-136-audit-all"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.consentId").value(consent.consentId()))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(3))
                .andExpect(jsonPath("$.entries[0].outcome").value("GRANTED"))
                .andExpect(jsonPath("$.entries[0].fromState").value("AUTHORISED"))
                .andExpect(jsonPath("$.entries[0].toState").value("CONSUMED"))
                .andExpect(jsonPath("$.entries[1].outcome").value("IDEMPOTENT_REPLAY"))
                .andExpect(jsonPath("$.entries[2].outcome").value("DENIED"))
                .andExpect(jsonPath("$.entries[2].fromState").value("CONSUMED"))
                .andExpect(jsonPath("$.entries[2].toState").value("CONSUMED"));

        // 5. Filter audit trail by idempotencyKey
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId())
                        .queryParam("idempotencyKey", "idem-136-http-1")
                        .with(pispJwt(consent.consentId())))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-FAPI-Interaction-ID"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(2));

        // 6. Empty audit trail returns GENESIS_HASH head pointer and verified empty list
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", "consent-no-events")
                        .with(pispJwt("consent-no-events")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Audit-Chain-Hash", PaymentConsentBindingAuditRecord.GENESIS_HASH))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(0));

        // 7. Unauthenticated audit trail access rejected fail-closed with 401
        mockMvc.perform(get("/open-banking/v3.1/pisp/consents/{consentId}/audit-trail", consent.consentId()))
                .andExpect(status().isUnauthorized());
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor pispJwt(
            String consentId
    ) {
        return jwt()
                .jwt(j -> j
                        .issuer("https://auth.xbank.local/realms/openfinance")
                        .audience(List.of("opf-openfinance-api"))
                        .expiresAt(Instant.now().plusSeconds(600))
                        .claim("client_id", "tpp-pisp-136")
                        .claim("identity_type", "TPP")
                        .claim("scope", "openfinance:payments")
                        .claim("consent_id", consentId)
                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-136")))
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
            return new InMemoryPaymentConsentBindingAuditAdapter();
        }

        @Bean
        BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
                InMemoryConsentRepository consentRepository,
                InMemoryPaymentInitiationBindingAdapter bindingAdapter,
                InMemoryPaymentConsentBindingAuditAdapter auditAdapter
        ) {
            return new PaymentInitiationConsentBindingService(
                    consentRepository,
                    bindingAdapter,
                    auditAdapter,
                    Clock.systemUTC()
            );
        }
    }
}
