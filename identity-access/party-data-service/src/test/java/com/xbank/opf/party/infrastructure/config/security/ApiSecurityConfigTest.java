package com.xbank.opf.party.infrastructure.config.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ProvisionTppUseCase;
import com.xbank.opf.party.application.port.in.TppProvisioningCommand;
import com.xbank.opf.party.application.port.in.TppProvisioningResult;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.model.TppReviewerDecision;
import com.xbank.opf.party.domain.port.out.IdpClient;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.DeveloperPortalSandboxController;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {ConsentController.class, TppProvisioningController.class, DeveloperPortalSandboxController.class})
@Import({ApiSecurityConfig.class, Fapi2JarmAndJweService.class})
class ApiSecurityConfigTest {
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ManageConsentUseCase manageConsentUseCase;

    @MockitoBean
    private ProvisionTppUseCase provisionTppUseCase;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void rejectsInternalConsentCreationWithoutJwt() throws Exception {
        mockMvc.perform(post("/internal/sca/consent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTppIdentityOnInternalConsentApi() throws Exception {
        mockMvc.perform(post("/internal/sca/consent")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-developer-api"))
                                .claim("scope", "portal:tpp.apply")
                                .claim("opf_identity_type", "TPP")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsInternalOperatorWithConsentScopeAndBoundClient() throws Exception {
        given(manageConsentUseCase.createConsent(isNull(), isNull()))
                .willReturn(Consent.create(
                        "c-11111111-1111-4111-8111-111111111111",
                        ConsentScope.parseRequired("accounts balances"),
                        Instant.parse("2026-07-02T08:00:00Z"),
                        Duration.ofMinutes(15)
                ));

        mockMvc.perform(post("/internal/sca/consent")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-internal-api"))
                                .claim("scope", "internal:consent.manage")
                                .claim("opf_identity_type", "INTERNAL_OPERATOR")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());

        verify(manageConsentUseCase).createConsent(isNull(), isNull());
    }

    @Test
    void rejectsTppProvisioningWhenInternalScopeIsMissing() throws Exception {
        mockMvc.perform(post("/internal/keycloak/provision")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-internal-api"))
                                .claim("scope", "internal:consent.manage")
                                .claim("opf_identity_type", "INTERNAL_OPERATOR")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void allowsTppProvisioningWithProvisioningScopeAndLfiIdentity() throws Exception {
        TppApplication application = TppApplication.submit(
                "tpp-app-123",
                "Nebras Pay",
                ConsentScope.parseRequired("accounts balances"),
                24.0d,
                TppReviewerDecision.NOT_REQUIRED,
                null,
                List.of(),
                Instant.parse("2026-07-02T08:00:00Z")
        );
        IdpClient client = new IdpClient(
                "keycloak",
                "tpp-nebras-pay",
                "secret",
                Instant.parse("2026-07-02T08:00:01Z")
        );
        given(provisionTppUseCase.provisionTpp(any(TppProvisioningCommand.class)))
                .willReturn(new TppProvisioningResult(
                        application.provision(client, Instant.parse("2026-07-02T08:00:01Z")),
                        client
                ));

        mockMvc.perform(post("/internal/keycloak/provision")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-internal-api"))
                                .claim("scope", "internal:tpp.provision")
                                .claim("opf_identity_type", "LFI")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tppName\":\"Nebras Pay\",\"requestedScopes\":\"accounts balances\"}"))
                .andExpect(status().isCreated());

        verify(provisionTppUseCase).provisionTpp(any(TppProvisioningCommand.class));
    }

    @Test
    void allowsCustomerIdentityOnConsentAuthorizeButRejectsOnCreationAndProvisioning() throws Exception {
        Consent authorized = Consent.create(
                "c-33333333-3333-4333-8333-333333333333",
                ConsentScope.parseRequired("accounts balances"),
                Instant.parse("2026-07-02T08:00:00Z"),
                Duration.ofMinutes(15)
        ).authorize(Instant.parse("2026-07-02T08:01:00Z"));
        given(manageConsentUseCase.authorizeConsent("c-33333333-3333-4333-8333-333333333333"))
                .willReturn(authorized);

        mockMvc.perform(post("/internal/sca/consent/c-33333333-3333-4333-8333-333333333333/authorize")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-internal-api"))
                                .claim("scope", "internal:consent.manage")
                                .claim("opf_identity_type", "CUSTOMER"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/internal/sca/consent")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-internal-api"))
                                .claim("scope", "internal:consent.manage")
                                .claim("opf_identity_type", "CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/keycloak/provision")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-internal-api"))
                                .claim("scope", "internal:tpp.provision")
                                .claim("opf_identity_type", "CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void enforcesIdentitySeparationOnDeveloperPortalSandbox() throws Exception {
        mockMvc.perform(get("/portal/sandbox/status")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-developer-api"))
                                .claim("scope", "portal:tpp.apply")
                                .claim("opf_identity_type", "TPP"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/portal/sandbox/status")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-developer-api"))
                                .claim("scope", "portal:tpp.apply")
                                .claim("opf_identity_type", "AGENT_FTE"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/portal/sandbox/status")
                        .with(jwt().jwt(token -> baseToken(token)
                                .audience(List.of("opf-developer-api"))
                                .claim("scope", "portal:tpp.apply")
                                .claim("opf_identity_type", "CUSTOMER"))))
                .andExpect(status().isForbidden());
    }

    private org.springframework.security.oauth2.jwt.Jwt.Builder baseToken(
            org.springframework.security.oauth2.jwt.Jwt.Builder token
    ) {
        return token
                .issuer(ISSUER)
                .subject("operator-123")
                .expiresAt(Instant.now().plus(Duration.ofMinutes(10)))
                .claim("client_id", "identity-access-test-client")
                .claim("cnf", Map.of("x5t#S256", "certificate-thumbprint"));
    }
}
