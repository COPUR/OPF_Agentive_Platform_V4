package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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
import com.xbank.opf.party.infrastructure.adapter.in.web.KubernetesHealthProbesController;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController;
import com.xbank.opf.party.infrastructure.config.security.DpopProofValidator.DpopValidationException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.crypto.SecretKey;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-53 (OPF-18.5): Executable Spring Security 7 auth, RBAC, and RFC 8705 mTLS regression matrix.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3")})
@WebMvcTest(controllers = {
        ConsentController.class,
        TppProvisioningController.class,
        DeveloperPortalSandboxController.class,
        KubernetesHealthProbesController.class,
        AuthRbacRegressionMatrixTest.OpenFinanceEdgeStubController.class
})
@Import({ApiSecurityConfig.class, Fapi2JarmAndJweService.class, AuthRbacRegressionMatrixTest.OpenFinanceEdgeStubController.class})
@TestPropertySource(properties = "management.endpoint.health.probes.enabled=true")
class AuthRbacRegressionMatrixTest {
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String CONSENT_ID = "c-53535353-5353-4353-8353-535353535353";
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-12T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ManageConsentUseCase manageConsentUseCase;

    @MockitoBean
    private ProvisionTppUseCase provisionTppUseCase;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @RestController
    static class OpenFinanceEdgeStubController {
        @PostMapping("/souq/tpps/apply")
        Map<String, String> applyForOnboarding() {
            return Map.of("status", "SUBMITTED");
        }

        @GetMapping("/open-banking/v3.1/aisp/accounts")
        Map<String, String> getAispAccounts() {
            return Map.of("status", "OK");
        }
    }

    @BeforeEach
    void stubUseCases() {
        Consent created = Consent.create(
                CONSENT_ID,
                ConsentScope.parseRequired("accounts balances"),
                FIXED_INSTANT,
                Duration.ofMinutes(15)
        );
        Consent authorized = created.authorize(FIXED_INSTANT.plusSeconds(30));
        Consent revoked = authorized.revoke(FIXED_INSTANT.plusSeconds(60));

        given(manageConsentUseCase.createConsent(isNull(), isNull())).willReturn(created);
        given(manageConsentUseCase.getConsent(CONSENT_ID)).willReturn(created);
        given(manageConsentUseCase.authorizeConsent(CONSENT_ID)).willReturn(authorized);
        given(manageConsentUseCase.validateAuthorizedConsent(eq(CONSENT_ID), eq("accounts"))).willReturn(authorized);
        given(manageConsentUseCase.revokeConsent(CONSENT_ID)).willReturn(revoked);

        TppApplication application = TppApplication.submit(
                "tpp-app-53",
                "Nebras Pay",
                ConsentScope.parseRequired("accounts balances"),
                24.0d,
                TppReviewerDecision.NOT_REQUIRED,
                null,
                List.of(),
                FIXED_INSTANT
        );
        IdpClient idpClient = new IdpClient("keycloak", "tpp-nebras-53", "secret-ref", FIXED_INSTANT);
        given(provisionTppUseCase.provisionTpp(any(TppProvisioningCommand.class)))
                .willReturn(new TppProvisioningResult(application.provision(idpClient, FIXED_INSTANT), idpClient));
    }

    private record MatrixCase(
            HttpMethod method,
            String path,
            String body,
            String roleLabel,
            String identityType,
            String audience,
            String scope,
            String issuer,
            boolean expired,
            boolean includeClientId,
            boolean includeCnf,
            int expectedStatus
    ) {
        @Override
        public String toString() {
            return method + " " + path + " [" + roleLabel + "] -> " + expectedStatus;
        }
    }

    static Stream<Arguments> authRbacMatrixCases() {
        return Stream.of(
                // Public actuator health probes (permitAll)
                Arguments.of(new MatrixCase(HttpMethod.GET, "/actuator/health", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/actuator/health/liveness", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/actuator/health/readiness", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 200)),

                // POST /internal/keycloak/provision
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-internal-api", "internal:tpp.provision", ISSUER, false, true, true, 201)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "LFI valid", "LFI", "opf-internal-api", "internal:tpp.provision", ISSUER, false, true, true, 201)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "AGENT_FTE valid", "AGENT_FTE", "opf-internal-api", "internal:tpp.provision", ISSUER, false, true, true, 201)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "TPP forbidden", "TPP", "opf-internal-api", "internal:tpp.provision", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "CUSTOMER forbidden", "CUSTOMER", "opf-internal-api", "internal:tpp.provision", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "wrong audience", "INTERNAL_OPERATOR", "opf-developer-api", "internal:tpp.provision", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "wrong scope", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "wrong issuer", "INTERNAL_OPERATOR", "opf-internal-api", "internal:tpp.provision", "https://rogue.idp.test", false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "expired JWT", "INTERNAL_OPERATOR", "opf-internal-api", "internal:tpp.provision", ISSUER, true, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "missing client_id", "INTERNAL_OPERATOR", "opf-internal-api", "internal:tpp.provision", ISSUER, false, false, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/keycloak/provision", "{}", "missing cnf", "INTERNAL_OPERATOR", "opf-internal-api", "internal:tpp.provision", ISSUER, false, true, false, 403)),

                // /internal/sca/** consent management
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent", "{}", "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent", "{}", "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 201)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent", "{}", "LFI valid", "LFI", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 201)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent", "{}", "AGENT_FTE valid", "AGENT_FTE", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 201)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent", "{}", "CUSTOMER forbidden on create", "CUSTOMER", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent", "{}", "TPP forbidden on create", "TPP", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),

                Arguments.of(new MatrixCase(HttpMethod.GET, "/internal/sca/consent/" + CONSENT_ID, null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/internal/sca/consent/" + CONSENT_ID, null, "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/internal/sca/consent/" + CONSENT_ID, null, "CUSTOMER forbidden on get", "CUSTOMER", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),

                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/validate", "{\"scope\":\"accounts\"}", "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/validate", "{\"scope\":\"accounts\"}", "LFI valid", "LFI", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/validate", "{\"scope\":\"accounts\"}", "TPP forbidden on validate", "TPP", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),

                Arguments.of(new MatrixCase(HttpMethod.DELETE, "/internal/sca/consent/" + CONSENT_ID, null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.DELETE, "/internal/sca/consent/" + CONSENT_ID, null, "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.DELETE, "/internal/sca/consent/" + CONSENT_ID, null, "CUSTOMER forbidden on delete", "CUSTOMER", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),

                // POST /internal/sca/consent/*/authorize (permits internal + CUSTOMER)
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/authorize", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/authorize", null, "CUSTOMER valid", "CUSTOMER", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/authorize", null, "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/authorize", null, "TPP forbidden", "TPP", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/internal/sca/consent/" + CONSENT_ID + "/authorize", null, "CUSTOMER wrong scope", "CUSTOMER", "opf-internal-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),

                // /portal/sandbox/** (permits TPP + INTERNAL_OPERATOR)
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/status", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/status", null, "TPP valid", "TPP", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/status", null, "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/status", null, "LFI forbidden", "LFI", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/status", null, "AGENT_FTE forbidden", "AGENT_FTE", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/status", null, "CUSTOMER forbidden", "CUSTOMER", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/portal/sandbox/tokens/simulate", "{\"clientId\":\"tpp-01\"}", "TPP valid", "TPP", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/openapi", null, "INTERNAL_OPERATOR valid", "INTERNAL_OPERATOR", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/portal/sandbox/catalogue", null, "TPP wrong audience", "TPP", "opf-internal-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),

                // POST /souq/tpps/** (permits TPP only)
                Arguments.of(new MatrixCase(HttpMethod.POST, "/souq/tpps/apply", "{}", "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/souq/tpps/apply", "{}", "TPP valid", "TPP", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/souq/tpps/apply", "{}", "INTERNAL_OPERATOR forbidden", "INTERNAL_OPERATOR", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/souq/tpps/apply", "{}", "AGENT_FTE forbidden", "AGENT_FTE", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.POST, "/souq/tpps/apply", "{}", "CUSTOMER forbidden", "CUSTOMER", "opf-developer-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),

                // GET /open-banking/v3.1/aisp/accounts (permits TPP only)
                Arguments.of(new MatrixCase(HttpMethod.GET, "/open-banking/v3.1/aisp/accounts", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/open-banking/v3.1/aisp/accounts", null, "TPP valid", "TPP", "opf-open-finance-api", "openfinance:accounts.read", ISSUER, false, true, true, 200)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/open-banking/v3.1/aisp/accounts", null, "LFI forbidden", "LFI", "opf-open-finance-api", "openfinance:accounts.read", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/open-banking/v3.1/aisp/accounts", null, "CUSTOMER forbidden", "CUSTOMER", "opf-open-finance-api", "openfinance:accounts.read", ISSUER, false, true, true, 403)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/open-banking/v3.1/aisp/accounts", null, "wrong scope", "TPP", "opf-open-finance-api", "portal:tpp.apply", ISSUER, false, true, true, 403)),

                // Unknown endpoint fails closed (anyRequest().authenticated())
                Arguments.of(new MatrixCase(HttpMethod.GET, "/unknown/unmapped", null, "ANONYMOUS", null, null, null, ISSUER, false, false, false, 401)),
                Arguments.of(new MatrixCase(HttpMethod.GET, "/unknown/unmapped", null, "authenticated 404", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage", ISSUER, false, true, true, 404))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("authRbacMatrixCases")
    void enforcesAuthRbacRegressionMatrixAcrossAllRoutes(MatrixCase mc) throws Exception {
        MockHttpServletRequestBuilder req = requestBuilder(mc.method(), mc.path());
        if (mc.body() != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(mc.body());
        }
        if (!"ANONYMOUS".equals(mc.roleLabel())) {
            req.with(jwt().jwt(builder -> {
                builder.issuer(mc.issuer())
                        .subject("sub-" + mc.identityType())
                        .audience(List.of(mc.audience()))
                        .expiresAt(mc.expired()
                                ? Instant.now().minusSeconds(60)
                                : Instant.now().plus(Duration.ofMinutes(10)))
                        .claim("scope", mc.scope())
                        .claim("opf_identity_type", mc.identityType());
                if (mc.includeClientId()) {
                    builder.claim("client_id", "matrix-client");
                }
                if (mc.includeCnf()) {
                    builder.claim("cnf", Map.of("x5t#S256", "certificate-thumbprint"));
                }
            }));
        }
        mockMvc.perform(req).andExpect(status().is(mc.expectedStatus()));
    }

    @Test
    void enforcesRfc8705MtlsCertificateBindingThroughMockMvcSecurityFilterChain() throws Exception {
        byte[] der = "gateway-leaf-cert-matrix".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(der);
        String hexHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(der));

        // 1. Valid Kong X-Client-Cert-Thumbprint -> 200
        mockMvc.perform(get("/portal/sandbox/status")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .with(jwt().jwt(t -> portalTppToken(t, thumbprint))))
                .andExpect(status().isOk());

        // 2. Mismatched X-Client-Cert-Thumbprint -> 403
        mockMvc.perform(get("/portal/sandbox/status")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, "mismatch_thumbprint_012345678901234567890123")
                        .with(jwt().jwt(t -> portalTppToken(t, thumbprint))))
                .andExpect(status().isForbidden());

        // 3. Trusted Istio XFCC SPIFFE + matching SHA-256 Hex Hash -> 200
        mockMvc.perform(get("/portal/sandbox/status")
                        .header(
                                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "By=spiffe://cluster.local/ns/opf-sandbox/sa/party;Hash=" + hexHash
                                        + ";URI=spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"
                        )
                        .with(jwt().jwt(t -> portalTppToken(t, thumbprint))))
                .andExpect(status().isOk());

        // 4. Untrusted Istio XFCC SPIFFE URI -> 403
        mockMvc.perform(get("/portal/sandbox/status")
                        .header(
                                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "Hash=" + hexHash + ";URI=spiffe://cluster.local/ns/evil/sa/attacker"
                        )
                        .with(jwt().jwt(t -> portalTppToken(t, thumbprint))))
                .andExpect(status().isForbidden());

        // 5. Missing Hash in Istio XFCC -> 403
        mockMvc.perform(get("/portal/sandbox/status")
                        .header(
                                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "URI=spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"
                        )
                        .with(jwt().jwt(t -> portalTppToken(t, thumbprint))))
                .andExpect(status().isForbidden());

        // 6. Malformed X-SSL-Client-Cert PEM -> 403
        mockMvc.perform(get("/portal/sandbox/status")
                        .header(MtlsCertificateBindingValidator.SSL_CLIENT_CERT_HEADER, "invalid%20pem")
                        .with(jwt().jwt(t -> portalTppToken(t, thumbprint))))
                .andExpect(status().isForbidden());
    }

    @Test
    void coversAuthorizationManagerFallbackClaimsAndJwtDecoderFactories() {
        OpenFinanceSecurityProperties props = new OpenFinanceSecurityProperties();
        JwtClaimAuthorizationManager twoArg = new JwtClaimAuthorizationManager(
                props,
                props.getInternalAudience(),
                props.getInternalIdentityTypes(),
                Set.of("SCOPE_internal:consent.manage")
        );
        JwtClaimAuthorizationManager fourArg = new JwtClaimAuthorizationManager(
                props,
                "",
                Set.of(),
                Set.of(),
                Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC)
        );

        // Non-JWT authentication must fail closed
        TestingAuthenticationToken nonJwt = new TestingAuthenticationToken("u", "p");
        assertThat(twoArg.authorize(() -> nonJwt, null).isGranted()).isFalse();

        // Collection claim identity_type + azp + opf_client_binding=DPOP without cnf
        props.setIssuer("");
        Jwt azpDpopJwt = Jwt.withTokenValue("tok")
                .header("alg", "none")
                .subject("op-1")
                .audience(List.of(props.getInternalAudience()))
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("azp", "mediator-azp")
                .claim("opf_client_binding", "DPOP")
                .claim("identity_type", List.of("internal_operator"))
                .build();
        JwtAuthenticationToken auth = new JwtAuthenticationToken(
                azpDpopJwt,
                List.of(new SimpleGrantedAuthority("SCOPE_internal:consent.manage"))
        );
        assertThat(twoArg.authorize(() -> auth, null).isGranted()).isTrue();
        assertThat(fourArg.authorize(() -> auth, null).isGranted()).isTrue();

        // requireClientBinding=false permits token without client_id/cnf
        props.setRequireClientBinding(false);
        Jwt minimalJwt = Jwt.withTokenValue("tok2")
                .header("alg", "none")
                .subject("op-2")
                .expiresAt(FIXED_INSTANT.plusSeconds(60))
                .build();
        assertThat(fourArg.authorize(
                () -> new JwtAuthenticationToken(minimalJwt, List.of()),
                null
        ).isGranted()).isTrue();

        // ApiSecurityConfig.jwtDecoder with jwk-set-uri + issuer
        ApiSecurityConfig config = new ApiSecurityConfig();
        OAuth2ResourceServerProperties jwkProps = new OAuth2ResourceServerProperties();
        jwkProps.getJwt().setJwkSetUri("https://idp.example.xbank.test/realms/opf-v4/protocol/openid-connect/certs");
        ApiSecurityConfig.SecurityPropertiesBinding secProps = new ApiSecurityConfig.SecurityPropertiesBinding();
        JwtDecoder jwkDecoder = config.jwtDecoder(secProps, jwkProps);
        assertThat(jwkDecoder).isInstanceOf(NimbusJwtDecoder.class);
    }

    @Test
    void coversMtlsDpopAndFapi2NegativeEdgeCases() throws Exception {
        // MtlsCertificateBindingValidator edge checks
        MtlsCertificateBindingValidator emptySpiffeValidator = new MtlsCertificateBindingValidator(Set.of());
        assertThat(emptySpiffeValidator.hasPresentedCertificate(null)).isFalse();
        assertThatThrownBy(() -> MtlsCertificateBindingValidator.computeX5tS256((X509Certificate) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MtlsCertificateBindingValidator.computeX5tS256(new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MtlsCertificateBindingValidator.hexSha256ToX5tS256(null))
                .isInstanceOf(MtlsCertificateBindingValidator.MtlsValidationException.class);
        assertThatThrownBy(() -> MtlsCertificateBindingValidator.hexSha256ToX5tS256("not-hex"))
                .isInstanceOf(MtlsCertificateBindingValidator.MtlsValidationException.class);
        assertThatThrownBy(() -> emptySpiffeValidator.validateRequest(null, mock(Jwt.class)))
                .isInstanceOf(MtlsCertificateBindingValidator.MtlsValidationException.class);

        X509Certificate badCert = mock(X509Certificate.class);
        when(badCert.getSubjectX500Principal()).thenReturn(new X500Principal("CN=tpp"));
        when(badCert.getEncoded()).thenThrow(new java.security.cert.CertificateEncodingException("bad"));
        org.springframework.mock.web.MockHttpServletRequest x509Req = new org.springframework.mock.web.MockHttpServletRequest();
        x509Req.setAttribute(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE, new X509Certificate[]{badCert});
        assertThatThrownBy(() -> MtlsCertificateBindingValidator.computeX5tS256(badCert))
                .isInstanceOf(MtlsCertificateBindingValidator.MtlsValidationException.class);
        assertThatThrownBy(() -> emptySpiffeValidator.validateRequest(
                x509Req,
                Jwt.withTokenValue("t").header("alg", "none").claim("cnf", Map.of("x5t#S256", "abc")).build()
        )).isInstanceOf(MtlsCertificateBindingValidator.MtlsValidationException.class);

        // DpopProofValidator ECDSA + negative error branches (without Ed25519 Tink runtime dep)
        DpopProofValidator dpop = new DpopProofValidator();
        ECKey ec = new ECKeyGenerator(Curve.P_256).keyID("ec-mat-1").generate();
        SignedJWT ecProof = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ec.toPublicJWK()).build(),
                new JWTClaimsSet.Builder()
                        .jwtID("jti-ec-mat-1")
                        .claim("htm", "GET")
                        .claim("htu", "https://api.xbank.test")
                        .issueTime(new Date())
                        .build()
        );
        ecProof.sign(new ECDSASigner(ec));
        assertThat(dpop.validate(ecProof.serialize(), "GET", "https://api.xbank.test", null, null).htu())
                .isEqualTo("https://api.xbank.test/");

        // Embedded private JWK ("d" member) in raw JWT header must fail closed
        String privHeaderJson = "{\"alg\":\"ES256\",\"typ\":\"dpop+jwt\",\"jwk\":" + ec.toJSONString() + "}";
        String privPayloadJson = "{\"jti\":\"jti-priv\",\"htm\":\"GET\",\"htu\":\"https://api.xbank.test\",\"iat\":"
                + (FIXED_INSTANT.getEpochSecond()) + "}";
        String privRawJwt = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(privHeaderJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(privPayloadJson.getBytes(StandardCharsets.UTF_8))
                + ".sig";
        assertThatThrownBy(() -> dpop.validate(privRawJwt, "GET", "https://api.xbank.test", null, null))
                .isInstanceOf(DpopValidationException.class)
                .satisfies(ex -> assertThat(((DpopValidationException) ex).getErrorCode())
                        .isIn("DPOP_PRIVATE_JWK_FORBIDDEN", "DPOP_MALFORMED"));

        // EC key used with RS256 header -> DPOP_KEY_ALG_MISMATCH
        RSAKey rsa = new RSAKeyGenerator(2048).keyID("rsa-mat-1").generate();
        SignedJWT mismatchAlg = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("dpop+jwt")).jwk(ec.toPublicJWK()).build(),
                new JWTClaimsSet.Builder().jwtID("jti-mis").claim("htm", "GET").claim("htu", "https://api.xbank.test").issueTime(new Date()).build()
        );
        mismatchAlg.sign(new RSASSASigner(rsa));
        assertThatThrownBy(() -> dpop.validate(mismatchAlg.serialize(), "GET", "https://api.xbank.test", null, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting(ex -> ((DpopValidationException) ex).getErrorCode())
                .isEqualTo("DPOP_KEY_ALG_MISMATCH");

        // Invalid htu scheme + missing iat -> DPOP_INVALID_HTU / DPOP_MISSING_IAT
        SignedJWT badHtu = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ec.toPublicJWK()).build(),
                new JWTClaimsSet.Builder().jwtID("jti-htu").claim("htm", "GET").claim("htu", "ftp://api.xbank.test/a").issueTime(new Date()).build()
        );
        badHtu.sign(new ECDSASigner(ec));
        assertThatThrownBy(() -> dpop.validate(badHtu.serialize(), "GET", "https://api.xbank.test/a", null, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting(ex -> ((DpopValidationException) ex).getErrorCode())
                .isEqualTo("DPOP_INVALID_HTU");

        SignedJWT missingIat = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ec.toPublicJWK()).build(),
                new JWTClaimsSet.Builder().jwtID("jti-noiat").claim("htm", "GET").claim("htu", "https://api.xbank.test").build()
        );
        missingIat.sign(new ECDSASigner(ec));
        assertThatThrownBy(() -> dpop.validate(missingIat.serialize(), "GET", "https://api.xbank.test", null, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting(ex -> ((DpopValidationException) ex).getErrorCode())
                .isEqualTo("DPOP_MISSING_IAT");

        // Fapi2JarmAndJweService negative branches
        Fapi2JarmAndJweService fapi2 = new Fapi2JarmAndJweService();
        KeyPair kp = fapi2.generateEphemeralRsaKeyPair();
        assertThat(fapi2.verifyPkceS256("a".repeat(64), "")).isFalse();
        assertThat(fapi2.verifyJarmResponse(null, kp.getPublic(), "aud", FIXED_INSTANT)).isFalse();
        assertThat(fapi2.verifyJarmResponse("not.three", kp.getPublic(), "aud", FIXED_INSTANT)).isFalse();
        SecretKey key = fapi2.generateA256GcmKey();
        assertThatThrownBy(() -> fapi2.decryptJwePayload("bad.jwe", key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DpopProofValidator.computeAccessTokenHash("   ")).isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequestBuilder requestBuilder(HttpMethod method, String path) {
        if (HttpMethod.POST.equals(method)) {
            return post(path);
        }
        if (HttpMethod.DELETE.equals(method)) {
            return delete(path);
        }
        return get(path);
    }

    private Jwt.Builder portalTppToken(Jwt.Builder token, String thumbprint) {
        return token
                .issuer(ISSUER)
                .subject("tpp-01")
                .audience(List.of("opf-developer-api"))
                .expiresAt(Instant.now().plus(Duration.ofMinutes(10)))
                .claim("scope", "portal:tpp.apply")
                .claim("opf_identity_type", "TPP")
                .claim("client_id", "portal-client")
                .claim("cnf", Map.of("x5t#S256", thumbprint));
    }
}
