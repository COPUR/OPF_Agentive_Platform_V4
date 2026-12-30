package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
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

@WebMvcTest(PaymentInitiationBindingController.class)
@Import({ApiSecurityConfig.class, PaymentInitiationBindingControllerTest.TestBeansConfig.class})
@TestPropertySource(properties = {
        "opf.security.issuer=https://auth.xbank.local/realms/openfinance",
        "opf.security.open-finance-audience=opf-openfinance-api",
        "opf.security.require-client-binding=true",
        "opf.security.require-mtls-header-binding=false"
})
class PaymentInitiationBindingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentService;

    @Test
    void returns201OnInitialBinding200OnIdempotentReplay409OnPayloadConflictAnd403OnConsentReplay() throws Exception {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        String payload = """
                {
                  "creditorAccount": "AE070331234567890123456",
                  "amount": 150.00,
                  "currency": "AED"
                }
                """;

        // 1. Initial binding -> 201 Created, X-Idempotent-Replay: false
        String body = mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-01")
                        .header("X-FAPI-Interaction-ID", "corr-pisp-happy")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-pisp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-01")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "corr-pisp-happy"))
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(jsonPath("$.paymentId").isNotEmpty())
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andExpect(jsonPath("$.auditId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String originalPaymentId = body.replaceAll(".*\"paymentId\":\"([^\"]+)\".*", "$1");

        // 2. Idempotent retry with exact same key + payload -> 200 OK, X-Idempotent-Replay: true, same paymentId
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-01")
                        .header("X-FAPI-Interaction-ID", "corr-pisp-retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-pisp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-01")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.paymentId").value(originalPaymentId))
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 3. Same Idempotency-Key with tampered amount -> 409 Conflict
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-01")
                        .header("X-FAPI-Interaction-ID", "corr-pisp-conflict")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":999.00,\"currency\":\"AED\"}")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-pisp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-01")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_CONFLICT"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // 4. Replay consumed single-use consent with a new Idempotency-Key -> 403 Forbidden
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-02")
                        .header("X-FAPI-Interaction-ID", "corr-pisp-replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-pisp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-01")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_ALREADY_CONSUMED"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());
    }

    @Test
    void resolvesAzpAndSubjectFallbacksGeneratesInteractionIdAndRejectsMismatchedOrUnauthenticatedRequests() throws Exception {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        // Mismatched consent_id claim -> 403 Forbidden
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-mismatch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":75.00,\"currency\":\"AED\"}")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("azp", "tpp-pisp-azp")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", "c-wrong-consent")
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-02")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_TOKEN_MISMATCH"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // azp client fallback + generated interaction ID -> 201 Created
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-azp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":88.50,\"currency\":\"AED\"}")
                        .with(jwt()
                                .jwt(j -> j
                                        .subject("tpp-pisp-sub")
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("azp", "tpp-pisp-azp")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-03")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-FAPI-Interaction-ID"))
                .andExpect(header().string("X-Idempotent-Replay", "false"))
                .andExpect(jsonPath("$.status").value("INITIATED"));

        // Missing JSON payload -> 403 INVALID_PAYMENT_REQUEST with auditId
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-empty-body")
                        .with(jwt()
                                .jwt(j -> j
                                        .issuer("https://auth.xbank.local/realms/openfinance")
                                        .audience(List.of("opf-openfinance-api"))
                                        .expiresAt(Instant.now().plusSeconds(600))
                                        .claim("client_id", "tpp-pisp-01")
                                        .claim("identity_type", "TPP")
                                        .claim("scope", "openfinance:payments")
                                        .claim("consent_id", consent.consentId())
                                        .claim("cnf", Map.of("x5t#S256", "cert-thumb-01")))
                                .authorities(
                                        new SimpleGrantedAuthority("SCOPE_openfinance:payments"),
                                        new SimpleGrantedAuthority("IDENTITY_TPP"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_REQUEST"))
                .andExpect(jsonPath("$.auditId").isNotEmpty());

        // Unauthenticated -> 401 Unauthorized
        mockMvc.perform(post("/open-banking/v3.1/pisp/consents/{consentId}/payments", consent.consentId())
                        .header("Idempotency-Key", "idem-http-131-unauth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"creditorAccount\":\"AE070331234567890123456\",\"amount\":10.00,\"currency\":\"AED\"}"))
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
