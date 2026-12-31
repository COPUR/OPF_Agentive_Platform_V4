package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.OzoneConnectConnectivityService;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import javax.security.auth.x500.X500Principal;
import org.mockito.Mockito;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * OPF-72: WebMvc security, mTLS fail-closed enforcement, and OpenAPI 3.1 parity tests for /hello, /hello-mtls, /echo-cert.
 */
@Tags({@Tag("mvp3"), @Tag("OPF-72")})
@WebMvcTest(controllers = {OzoneConnectConnectivityController.class})
@Import({
        ApiSecurityConfig.class,
        OzoneConnectConnectivityControllerWebMvcTest.ConnectivityTestConfig.class
})
class OzoneConnectConnectivityControllerWebMvcTest {

    @TestConfiguration
    static class ConnectivityTestConfig {
        @Bean
        OzoneConnectConnectivityService ozoneConnectConnectivityService() {
            return new OzoneConnectConnectivityService("party-data-service", 250L, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final byte[] HUB_CERT_BYTES = "opf-72-api-hub-mtls-cert".getBytes(StandardCharsets.UTF_8);
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(HUB_CERT_BYTES);
    private static final String WRONG_THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "rogue-client-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void stubTokens() {
        given(jwtDecoder.decode("hub-connectivity-token")).willReturn(Jwt.withTokenValue("hub-connectivity-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "nebras-api-hub-probe")
                .claim("aud", List.of("opf-internal-api"))
                .claim("opf_identity_type", "LFI")
                .claim("scope", "internal:connectivity.check")
                .claim("client_id", "nebras-api-hub")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode("tpp-forbidden-token")).willReturn(Jwt.withTokenValue("tpp-forbidden-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "tpp-unauthorized")
                .claim("aud", List.of("opf-internal-api"))
                .claim("opf_identity_type", "TPP")
                .claim("scope", "internal:connectivity.check")
                .claim("client_id", "tpp-unauthorized")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());
    }

    @Test
    void enforcesAuthMtlsFailClosedSecretFreeEchoAndOpenApi31Parity() throws Exception {
        String hexSha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(HUB_CERT_BYTES));

        // 1. Unauthenticated -> 401; TPP identity -> 403
        mockMvc.perform(get("/hello")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/hello-mtls")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/echo-cert")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/hello").header("Authorization", "Bearer tpp-forbidden-token"))
                .andExpect(status().isForbidden());

        // 2. GET /hello succeeds for authenticated API Hub LFI role
        mockMvc.perform(get("/hello").header("Authorization", "Bearer hub-connectivity-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.ozoneConnectVersion").value("v2.1"))
                .andExpect(jsonPath("$.mtlsVerified").value(false));

        // 3. GET /hello-mtls and GET /echo-cert WITHOUT valid client cert -> REFUSED 403 fail-closed
        mockMvc.perform(get("/hello-mtls").header("Authorization", "Bearer hub-connectivity-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MTLS_CERT_MISSING"));

        mockMvc.perform(get("/echo-cert").header("Authorization", "Bearer hub-connectivity-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MTLS_CERT_MISSING"));

        // 4. Mismatched thumbprint or untrusted SPIFFE XFCC -> REFUSED 403
        mockMvc.perform(get("/hello-mtls")
                        .header("Authorization", "Bearer hub-connectivity-token")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, WRONG_THUMBPRINT))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/hello-mtls")
                        .header("Authorization", "Bearer hub-connectivity-token")
                        .header(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "Hash=" + hexSha256 + ";URI=spiffe://cluster.local/ns/default/sa/untrusted"))
                .andExpect(status().isForbidden());

        // 5. Valid Kong thumbprint -> GET /hello-mtls 200 & GET /echo-cert 200 with zero secrets exposed
        mockMvc.perform(get("/hello-mtls")
                        .header("Authorization", "Bearer hub-connectivity-token")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.mtlsVerified").value(true));

        String echoJson = mockMvc.perform(get("/echo-cert")
                        .header("Authorization", "Bearer hub-connectivity-token")
                        .header(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                                "Hash=" + hexSha256 + ";URI=spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway;Subject=\"CN=nebras-hub,C=AE\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.thumbprintX5tS256").value(THUMBPRINT))
                .andExpect(jsonPath("$.certificateSource").value("X-Forwarded-Client-Cert"))
                .andExpect(jsonPath("$.peerPrincipal").value("spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"))
                .andReturn().getResponse().getContentAsString();
        assertThat(echoJson).doesNotContain("PRIVATE KEY", "hub-connectivity-token", "password", "secret");

        // 5b. Servlet X509Certificate attribute -> GET /echo-cert extracts public X.509 subject/issuer/serial/validity
        X509Certificate x509 = Mockito.mock(X509Certificate.class);
        given(x509.getEncoded()).willReturn(HUB_CERT_BYTES);
        given(x509.getSubjectX500Principal()).willReturn(new X500Principal("CN=api-hub-x509,O=Nebras,C=AE"));
        given(x509.getIssuerX500Principal()).willReturn(new X500Principal("CN=Nebras Root CA,C=AE"));
        given(x509.getSerialNumber()).willReturn(BigInteger.valueOf(0x72ab));
        given(x509.getNotBefore()).willReturn(Date.from(Instant.now().minusSeconds(3600)));
        given(x509.getNotAfter()).willReturn(Date.from(Instant.now().plusSeconds(3600)));

        mockMvc.perform(get("/echo-cert")
                        .header("Authorization", "Bearer hub-connectivity-token")
                        .requestAttr(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE, new X509Certificate[]{x509}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.certificateSource").value("SERVLET_X509"))
                .andExpect(jsonPath("$.subjectDn").value("CN=api-hub-x509,O=Nebras,C=AE"))
                .andExpect(jsonPath("$.issuerDn").value("CN=Nebras Root CA,C=AE"))
                .andExpect(jsonPath("$.serialNumber").value("72ab"));

        // 6. OpenAPI 3.1 contract parity
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        Set<String> mapped = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream())
                .collect(Collectors.toSet());
        for (String p : List.of("/hello", "/hello-mtls", "/echo-cert")) {
            assertThat(spec).contains(p + ":");
            assertThat(mapped).contains(p);
        }
    }
}
