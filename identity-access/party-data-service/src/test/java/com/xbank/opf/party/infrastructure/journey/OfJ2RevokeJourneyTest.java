package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.AispDataService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.infrastructure.adapter.in.web.AispDataSharingController;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-45 / OPF-33 cumulative regression journey (MVP-2 OF-J2-REVOKE):
 * proves instant revocation halts AISP access immediately, unusable consents
 * and out-of-permission reads are refused, and mTLS certificate binding is enforced.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("OF-J2-REVOKE")})
@WebMvcTest(controllers = {
        ConsentController.class,
        AispDataSharingController.class
})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryAispDataAdapter.class,
        OfJ2RevokeJourneyTest.RevokeJourneyConfig.class
})
class OfJ2RevokeJourneyTest {

    @TestConfiguration
    static class RevokeJourneyConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        AispDataService aispDataService(
                ConsentManagementService consentService,
                InMemoryAispDataAdapter aispDataAdapter
        ) {
            return new AispDataService(consentService, aispDataAdapter, 50);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InMemoryConsentRepository consentRepository;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void revokingAuthorisedAisConsentImmediatelyBlocksSubsequentReads() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j2-revoke-cert".getBytes(StandardCharsets.UTF_8));
        String operatorToken = registerJwt("tok-rev-op", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-rev-cust", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppAispToken = registerJwt("tok-rev-tpp", "TPP", "opf-open-finance-api",
                "openfinance:accounts.read", thumbprint);

        MvcResult created = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"accounts balances transactions\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(created.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Authorised"));

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Data.Account[0].AccountId").isNotEmpty());

        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Revoked"))
                .andExpect(jsonPath("$.revokedAt").isNotEmpty());

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));
    }

    @Test
    void unusableConsentsPendingAndExpiredAndScopeOverreachAreRefused() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j2-revoke-cert".getBytes(StandardCharsets.UTF_8));
        String operatorToken = registerJwt("tok-rev-op-2", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-rev-cust-2", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppAispToken = registerJwt("tok-rev-tpp-2", "TPP", "opf-open-finance-api",
                "openfinance:accounts.read", thumbprint);

        // Pending consent
        MvcResult pendingRes = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"accounts\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String pendingId = JSON.readTree(pendingRes.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", pendingId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // Expired consent
        Instant createdAt = Instant.now().minusSeconds(3600);
        Consent expiredConsent = Consent.create(
                        "c-j2-expired-001",
                        ConsentScope.parseRequired("accounts"),
                        createdAt,
                        Duration.ofMinutes(15))
                .authorize(createdAt.plusSeconds(60));
        consentRepository.save(expiredConsent);

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", "c-j2-expired-001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // Out-of-scope permission on authorised accounts-only consent
        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", pendingId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts/{accountId}/balances", "OPF-ACC-001")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", pendingId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_SCOPE_INSUFFICIENT"));
    }

    @Test
    void mismatchedMtlsCertificateThumbprintIsRefused() throws Exception {
        String expectedThumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j2-revoke-cert".getBytes(StandardCharsets.UTF_8));
        String wrongThumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "attacker-cert".getBytes(StandardCharsets.UTF_8));
        String tppAispToken = registerJwt("tok-rev-tpp-mtls", "TPP", "opf-open-finance-api",
                "openfinance:accounts.read", expectedThumbprint);

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, wrongThumbprint)
                        .header("X-Consent-ID", "c-any"))
                .andExpect(status().isForbidden());
    }

    private String registerJwt(
            String tokenValue,
            String identityType,
            String audience,
            String scope,
            String thumbprint
    ) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject("subject-" + identityType.toLowerCase())
                .audience(List.of(audience))
                .issuedAt(now.minusSeconds(10))
                .expiresAt(now.plusSeconds(300))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("client_id", "al-tareq-client-1")
                .claim("cnf", Map.of("x5t#S256", thumbprint))
                .build();
        given(jwtDecoder.decode(tokenValue)).willReturn(jwt);
        return tokenValue;
    }
}
