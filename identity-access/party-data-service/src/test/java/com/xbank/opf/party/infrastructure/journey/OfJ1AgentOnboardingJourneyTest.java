package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.AispDataService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.TppProvisioningService;
import com.xbank.opf.party.infrastructure.adapter.in.web.AispDataSharingController;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.DeveloperPortalSandboxController;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController;
import com.xbank.opf.party.infrastructure.adapter.out.idp.LocalIdpClientProvisioningAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-33 / OPF-37 (OF-J1): Executable end-to-end journey test for Open Finance
 * Agent Onboarding, AIS Data View (accounts, balances, transactions), and
 * Instant Revocation through the Spring Security FAPI/JWT/mTLS filter chain.
 */
@Tags({@Tag("mvp"), @Tag("mvp-v0.1"), @Tag("OF-J1")})
@WebMvcTest(controllers = {
        ConsentController.class,
        TppProvisioningController.class,
        DeveloperPortalSandboxController.class,
        AispDataSharingController.class
})
@Import({
        ApiSecurityConfig.class,
        Fapi2JarmAndJweService.class,
        TppProvisioningService.class,
        InMemoryConsentRepository.class,
        InMemoryAispDataAdapter.class,
        InMemoryTppApplicationRepository.class,
        LocalIdpClientProvisioningAdapter.class,
        OfJ1AgentOnboardingJourneyTest.JourneyServicesConfig.class
})
class OfJ1AgentOnboardingJourneyTest {

    @TestConfiguration
    static class JourneyServicesConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        AispDataService aispDataService(ConsentManagementService consentService, InMemoryAispDataAdapter adapter) {
            return new AispDataService(consentService, adapter, 50);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOfJ1OnboardingConsentAisViewAndInstantRevocationThroughAuthChain() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j1-gateway-cert".getBytes(StandardCharsets.UTF_8));

        String operatorToken = registerJwt("tok-operator", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:tpp.provision internal:consent.manage", thumbprint);
        String portalToken = registerJwt("tok-portal", "TPP", "opf-developer-api",
                "portal:tpp.apply", thumbprint);
        String customerToken = registerJwt("tok-customer", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppAispToken = registerJwt("tok-tpp-aisp", "TPP", "opf-open-finance-api",
                "openfinance:accounts.read", thumbprint);

        // 1. TPP / Agent onboarding provisioning
        MvcResult provisionRes = mockMvc.perform(post("/internal/keycloak/provision")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "tppName": "AlTareq Agent TPP",
                                  "requestedScopes": "accounts balances transactions",
                                  "riskScore": 0.12,
                                  "reviewer": "compliance-officer",
                                  "reviewerDecision": "APPROVED",
                                  "evidence": [{"evidenceType": "CBUAE_LICENSE", "reference": "LIC-2026-01"}]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.clientId").isNotEmpty())
                .andReturn();
        String clientId = JSON.readTree(provisionRes.getResponse().getContentAsString()).path("clientId").asText();
        assertThat(clientId).isNotBlank();

        // 2. Developer sandbox PKCE/FAPI2 simulation for onboarded client
        mockMvc.perform(post("/portal/sandbox/tokens/simulate")
                        .header("Authorization", "Bearer " + portalToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-FAPI-Interaction-ID", "fapi-j1-sandbox-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":\"" + clientId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeChallengeMethod").value("S256"));

        // 3. Agent requests AIS consent
        MvcResult createRes = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"accounts balances transactions\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AwaitingAuthorisation"))
                .andReturn();
        String consentId = JSON.readTree(createRes.getResponse().getContentAsString()).path("consentId").asText();

        // 4. Guardrail: awaiting consent cannot read AIS accounts (fails closed 409)
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j1-preauth"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 5. Customer authorizes consent at LFI
        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Authorised"));

        // 6. Agent reads accounts, balances, and transactions
        MvcResult accountsRes = mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j1-acct-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j1-acct-1"))
                .andExpect(jsonPath("$.Data.Account").isArray())
                .andExpect(jsonPath("$.Data.Account[0].AccountId").isNotEmpty())
                .andReturn();
        JsonNode accountNode = JSON.readTree(accountsRes.getResponse().getContentAsString())
                .path("Data").path("Account").get(0);
        String accountId = accountNode.path("AccountId").asText();

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts/{accountId}/balances", accountId)
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j1-bal-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j1-bal-1"))
                .andExpect(jsonPath("$.Data.Balance[0].Amount.Currency").value("AED"));

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts/{accountId}/transactions", accountId)
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j1-tx-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j1-tx-1"))
                .andExpect(jsonPath("$.Data.Transaction").isArray());

        // 7. Scope isolation: accounts-only consent cannot read balances
        MvcResult narrowRes = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"accounts\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String narrowConsentId = JSON.readTree(narrowRes.getResponse().getContentAsString()).path("consentId").asText();
        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", narrowConsentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts/{accountId}/balances", accountId)
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", narrowConsentId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_SCOPE_INSUFFICIENT"));

        // 8. Instant revocation guardrail: DELETE revokes and subsequent AISP reads fail closed
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Revoked"))
                .andExpect(jsonPath("$.requiresReauthentication").value(true));

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts/{accountId}/balances", accountId)
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts/{accountId}/transactions", accountId)
                        .header("Authorization", "Bearer " + tppAispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict());

        // 9. OpenAPI 3.1 contract parity check
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec)
                .contains("/open-banking/v3.1/aisp/accounts/{accountId}/balances:")
                .contains("/open-banking/v3.1/aisp/accounts/{accountId}/transactions:");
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
