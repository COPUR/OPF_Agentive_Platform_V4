package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.TrustFrameworkDcrService;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.infrastructure.adapter.in.web.TrustFrameworkDcrController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.DryRunSoftwareStatementVerifierAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-27 (OF-04): Executable end-to-end journey test for Trust Framework
 * directory onboarding, Software Statement Assertion (SSA) verification,
 * role-scoped Dynamic Client Registration (BDSP, BSIP, INSURANCE), negative
 * cross-role authorization guards, idempotency, and outbox CloudEvents.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-04")})
@WebMvcTest(controllers = {TrustFrameworkDcrController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryTrustFrameworkRepositoryAdapter.class,
        DryRunSoftwareStatementVerifierAdapter.class,
        Of04TrustFrameworkDcrJourneyTest.JourneyConfig.class
})
class Of04TrustFrameworkDcrJourneyTest {

    @TestConfiguration
    static class JourneyConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        TrustFrameworkDcrService trustFrameworkDcrService(
                InMemoryTrustFrameworkRepositoryAdapter repository,
                DryRunSoftwareStatementVerifierAdapter ssaVerifier
        ) {
            return new TrustFrameworkDcrService(repository, ssaVerifier, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-of04-gateway-cert".getBytes(StandardCharsets.UTF_8));
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOf04TrustFrameworkDirectorySsaDcrRoleScopingAndNegativeGuards() throws Exception {
        String opsToken = "ops-trust-token";
        String tppToken = "tpp-portal-token";

        given(jwtDecoder.decode(opsToken)).willReturn(Jwt.withTokenValue(opsToken)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "ops-directory-1")
                .claim("aud", List.of("opf-internal-api"))
                .claim("identity_type", "INTERNAL_OPERATOR")
                .claim("scope", "internal:consent.manage")
                .claim("azp", "internal-console")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode(tppToken)).willReturn(Jwt.withTokenValue(tppToken)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "tpp-onboarding-1")
                .claim("aud", List.of("opf-developer-api"))
                .claim("identity_type", "TPP")
                .claim("scope", "portal:tpp.apply")
                .claim("azp", "tpp-portal-app")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        // 1. Register BDSP + BSIP + INSURANCE directory participants via internal admin endpoint
        MvcResult bdspResp = mockMvc.perform(post("/internal/sca/trust-framework/participants")
                        .header("Authorization", "Bearer " + opsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "organisationName": "Al Etihad Data Fintech LLC",
                                  "jurisdiction": "AE-ADGM",
                                  "directoryId": "dir-bdsp-01",
                                  "roles": ["BDSP"],
                                  "jwksUri": "https://bdsp.tpp.example/jwks.json"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles[0]").value("BDSP"))
                .andReturn();
        String bdspParticipantId = JSON.readTree(bdspResp.getResponse().getContentAsString())
                .get("participantId").asText();

        MvcResult insResp = mockMvc.perform(post("/internal/sca/trust-framework/participants")
                        .header("Authorization", "Bearer " + opsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "organisationName": "Emirates Shield InsureTech PJSC",
                                  "jurisdiction": "AE-DIFC",
                                  "directoryId": "dir-ins-01",
                                  "roles": ["INSURANCE", "BSIP"],
                                  "jwksUri": "https://insure.tpp.example/jwks.json"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        String insParticipantId = JSON.readTree(insResp.getResponse().getContentAsString())
                .get("participantId").asText();

        // 2. TPP reads Trust Framework directory
        mockMvc.perform(get("/souq/trust-framework/directory")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));

        // 3. Positive DCR for BDSP client (accounts:read + balances:read)
        String bdspSsa = "ssa-v1:" + bdspParticipantId + ":sw-bdsp-01:BDSP:VALID";
        MvcResult bdspDcr = mockMvc.perform(post("/souq/trust-framework/dcr/register")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "dcr-idem-bdsp-1")
                        .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "softwareStatement": "%s",
                                  "clientName": "Al Etihad PFM Client",
                                  "requestedRoles": ["BDSP"],
                                  "requestedScopes": ["accounts:read", "balances:read"],
                                  "redirectUris": ["https://bdsp.tpp.example/callback"]
                                }
                                """.formatted(bdspSsa)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grantedRoles[0]").value("BDSP"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        JsonNode bdspClientJson = JSON.readTree(bdspDcr.getResponse().getContentAsString());
        String bdspClientId = bdspClientJson.get("clientId").asText();

        // Idempotent replay with same Idempotency-Key returns same clientId
        mockMvc.perform(post("/souq/trust-framework/dcr/register")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "dcr-idem-bdsp-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "softwareStatement": "%s",
                                  "clientName": "Al Etihad PFM Client",
                                  "requestedRoles": ["BDSP"],
                                  "requestedScopes": ["accounts:read", "balances:read"],
                                  "redirectUris": ["https://bdsp.tpp.example/callback"]
                                }
                                """.formatted(bdspSsa)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.clientId").value(bdspClientId));

        // 4. Positive role-scope check succeeds for BDSP + accounts:read
        mockMvc.perform(post("/souq/trust-framework/dcr/" + bdspClientId + "/authorize-check")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requiredRole": "BDSP",
                                  "requiredScope": "accounts:read"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorized").value(true));

        // 5. NEGATIVE: BDSP client cannot execute BSIP payment scope (403)
        mockMvc.perform(post("/souq/trust-framework/dcr/" + bdspClientId + "/authorize-check")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requiredRole": "BSIP",
                                  "requiredScope": "payments:write"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRUST_FRAMEWORK_ROLE_FORBIDDEN"));

        // 6. NEGATIVE: BDSP-only TPP cannot escalate privileges via DCR requesting payments:write (403)
        mockMvc.perform(post("/souq/trust-framework/dcr/register")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "dcr-idem-escalate-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "softwareStatement": "%s",
                                  "clientName": "Escalation Attempt",
                                  "requestedRoles": ["BDSP"],
                                  "requestedScopes": ["payments:write"],
                                  "redirectUris": ["https://bdsp.tpp.example/callback"]
                                }
                                """.formatted(bdspSsa)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TRUST_FRAMEWORK_ROLE_FORBIDDEN"));

        // 7. NEGATIVE: Expired/invalid SSA rejected (400)
        mockMvc.perform(post("/souq/trust-framework/dcr/register")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "dcr-idem-expired-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "softwareStatement": "ssa-v1:%s:sw-ins-01:INSURANCE:EXPIRED",
                                  "clientName": "Expired SSA Client",
                                  "requestedRoles": ["INSURANCE"],
                                  "requestedScopes": ["insurance:read"],
                                  "redirectUris": ["https://insure.tpp.example/callback"]
                                }
                                """.formatted(insParticipantId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRUST_FRAMEWORK_REQUEST"));

        // 8. Positive INSURANCE + BSIP client registration
        String insSsa = "ssa-v1:" + insParticipantId + ":sw-ins-01:INSURANCE,BSIP:VALID";
        mockMvc.perform(post("/souq/trust-framework/dcr/register")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "dcr-idem-ins-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "softwareStatement": "%s",
                                  "clientName": "Emirates Shield Quotes & PISP",
                                  "requestedRoles": ["INSURANCE", "BSIP"],
                                  "requestedScopes": ["insurance:read", "insurance:quotes.write", "payments:write"],
                                  "redirectUris": ["https://insure.tpp.example/callback"]
                                }
                                """.formatted(insSsa)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // 9. Revoke BDSP participant -> subsequent authorize-check fails closed (403) + outbox has CloudEvents
        mockMvc.perform(post("/internal/sca/trust-framework/participants/" + bdspParticipantId + "/revoke")
                        .header("Authorization", "Bearer " + opsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"));

        mockMvc.perform(post("/souq/trust-framework/dcr/" + bdspClientId + "/authorize-check")
                        .header("Authorization", "Bearer " + tppToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requiredRole": "BDSP",
                                  "requiredScope": "accounts:read"
                                }
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/internal/sca/trust-framework/outbox")
                        .header("Authorization", "Bearer " + opsToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3));

        assertThat(TrustFrameworkRole.BDSP.allowsScope("accounts:read")).isTrue();
        assertThat(TrustFrameworkRole.BSIP.allowsScope("vrp:write")).isTrue();
        assertThat(TrustFrameworkRole.INSURANCE.allowsScope("insurance:quotes.write")).isTrue();
    }
}
