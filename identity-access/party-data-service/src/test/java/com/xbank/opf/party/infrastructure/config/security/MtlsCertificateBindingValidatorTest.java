package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator.MtlsValidationException;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator.MtlsValidationResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

class MtlsCertificateBindingValidatorTest {
    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Set<String> ALLOWED_SPIFFE = Set.of(
            "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
            "spiffe://cluster.local/ns/opf-sandbox/sa/cognitive-layer"
    );

    private final MtlsCertificateBindingValidator validator =
            new MtlsCertificateBindingValidator(ALLOWED_SPIFFE, FIXED_CLOCK);

    @Test
    void validatesKongClientCertThumbprintHeaderMatchingCnfClaim() {
        byte[] syntheticDer = "tpp-client-certificate-der-fixture-01".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(syntheticDer);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint);

        MtlsValidationResult result = validator.validateRequest(request, jwtWithThumbprint(thumbprint));
        assertThat(result.thumbprint()).isEqualTo(thumbprint);
        assertThat(result.source()).isEqualTo(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER);
        assertThat(result.peerPrincipal()).isEqualTo("kong-mtls-gateway");
    }

    @Test
    void rejectsMismatchedKongThumbprintHeader() {
        String expected = MtlsCertificateBindingValidator.computeX5tS256("cert-a".getBytes(StandardCharsets.UTF_8));
        String presented = MtlsCertificateBindingValidator.computeX5tS256("cert-b".getBytes(StandardCharsets.UTF_8));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, presented);

        assertThatThrownBy(() -> validator.validateRequest(request, jwtWithThumbprint(expected)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_THUMBPRINT_MISMATCH");
    }

    @Test
    void validatesIstioEnvoyXfccHexHashAndTrustedSpiffePrincipal() throws Exception {
        byte[] syntheticDer = "istio-kong-gateway-leaf-cert".getBytes(StandardCharsets.UTF_8);
        byte[] sha256 = MessageDigest.getInstance("SHA-256").digest(syntheticDer);
        String hexHash = HexFormat.of().formatHex(sha256);
        String expectedThumbprint = MtlsCertificateBindingValidator.hexSha256ToX5tS256(hexHash);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(
                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                "By=spiffe://cluster.local/ns/opf-sandbox/sa/party-data-service;"
                        + "Hash=" + hexHash + ";"
                        + "Subject=\"CN=kong-gateway\";"
                        + "URI=spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"
        );

        MtlsValidationResult result = validator.validateRequest(request, jwtWithThumbprint(expectedThumbprint));
        assertThat(result.thumbprint()).isEqualTo(expectedThumbprint);
        assertThat(result.source()).isEqualTo(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER);
        assertThat(result.peerPrincipal()).isEqualTo("spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway");
    }

    @Test
    void rejectsUntrustedIstioSpiffePrincipalInXfccHeader() throws Exception {
        byte[] sha256 = MessageDigest.getInstance("SHA-256").digest("mesh-cert".getBytes(StandardCharsets.UTF_8));
        String hexHash = HexFormat.of().formatHex(sha256);
        String thumbprint = MtlsCertificateBindingValidator.hexSha256ToX5tS256(hexHash);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(
                MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER,
                "Hash=" + hexHash + ";URI=spiffe://cluster.local/ns/untrusted/sa/rogue-pod"
        );

        assertThatThrownBy(() -> validator.validateRequest(request, jwtWithThumbprint(thumbprint)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_SPIFFE_UNTRUSTED");
    }

    @Test
    void validatesDirectServletX509CertificateAndRejectsExpiredOrNotYetValidCerts() throws Exception {
        byte[] der = "servlet-x509-leaf-cert".getBytes(StandardCharsets.UTF_8);
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(der);

        X509Certificate validCert = mock(X509Certificate.class);
        when(validCert.getEncoded()).thenReturn(der);
        when(validCert.getNotBefore()).thenReturn(Date.from(NOW.minusSeconds(3600)));
        when(validCert.getNotAfter()).thenReturn(Date.from(NOW.plusSeconds(3600)));
        when(validCert.getSubjectX500Principal()).thenReturn(new X500Principal("CN=tpp-nebras-01"));

        MockHttpServletRequest validRequest = new MockHttpServletRequest();
        validRequest.setAttribute(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE, new X509Certificate[]{validCert});

        MtlsValidationResult result = validator.validateRequest(validRequest, jwtWithThumbprint(thumbprint));
        assertThat(result.source()).isEqualTo("SERVLET_X509");
        assertThat(result.peerPrincipal()).contains("CN=tpp-nebras-01");

        X509Certificate expiredCert = mock(X509Certificate.class);
        when(expiredCert.getNotBefore()).thenReturn(Date.from(NOW.minusSeconds(7200)));
        when(expiredCert.getNotAfter()).thenReturn(Date.from(NOW.minusSeconds(60)));
        MockHttpServletRequest expiredRequest = new MockHttpServletRequest();
        expiredRequest.setAttribute(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE, new X509Certificate[]{expiredCert});

        assertThatThrownBy(() -> validator.validateRequest(expiredRequest, jwtWithThumbprint(thumbprint)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_CERT_EXPIRED");

        X509Certificate futureCert = mock(X509Certificate.class);
        when(futureCert.getNotBefore()).thenReturn(Date.from(NOW.plusSeconds(600)));
        when(futureCert.getNotAfter()).thenReturn(Date.from(NOW.plusSeconds(7200)));
        MockHttpServletRequest futureRequest = new MockHttpServletRequest();
        futureRequest.setAttribute(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE, new X509Certificate[]{futureCert});

        assertThatThrownBy(() -> validator.validateRequest(futureRequest, jwtWithThumbprint(thumbprint)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_CERT_NOT_YET_VALID");
    }

    @Test
    void rejectsMissingCertificateMissingCnfAndMalformedHeaders() {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256("fixture".getBytes(StandardCharsets.UTF_8));
        MockHttpServletRequest emptyRequest = new MockHttpServletRequest();

        assertThat(validator.hasPresentedCertificate(emptyRequest)).isFalse();
        assertThatThrownBy(() -> validator.validateRequest(emptyRequest, jwtWithThumbprint(thumbprint)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_CERT_MISSING");

        Jwt jwtWithoutX5t = Jwt.withTokenValue("tok")
                .header("alg", "RS256")
                .subject("tpp-01")
                .claim("cnf", Map.of("jkt", "dpop-only"))
                .build();
        MockHttpServletRequest requestWithHeader = new MockHttpServletRequest();
        requestWithHeader.addHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint);
        assertThatThrownBy(() -> validator.validateRequest(requestWithHeader, jwtWithoutX5t))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_CNF_MISSING");

        MockHttpServletRequest malformedThumbprintRequest = new MockHttpServletRequest();
        malformedThumbprintRequest.addHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, "bad!value");
        assertThatThrownBy(() -> validator.validateRequest(malformedThumbprintRequest, jwtWithThumbprint(thumbprint)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_CERT_MALFORMED");

        MockHttpServletRequest malformedPemRequest = new MockHttpServletRequest();
        malformedPemRequest.addHeader(MtlsCertificateBindingValidator.SSL_CLIENT_CERT_HEADER, "not-a-pem-cert");
        assertThatThrownBy(() -> validator.validateRequest(malformedPemRequest, jwtWithThumbprint(thumbprint)))
                .isInstanceOf(MtlsValidationException.class)
                .extracting(ex -> ((MtlsValidationException) ex).getErrorCode())
                .isEqualTo("MTLS_CERT_MALFORMED");
    }

    @Test
    void authorizationManagerEnforcesStrictMtlsWhenEnabledAndRejectsMismatchAlways() {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256("tpp-cert".getBytes(StandardCharsets.UTF_8));
        String wrongThumbprint = MtlsCertificateBindingValidator.computeX5tS256("other-cert".getBytes(StandardCharsets.UTF_8));

        OpenFinanceSecurityProperties strictProps = new OpenFinanceSecurityProperties();
        strictProps.setRequireMtlsHeaderBinding(true);
        JwtClaimAuthorizationManager strictManager = new JwtClaimAuthorizationManager(
                strictProps,
                strictProps.getInternalAudience(),
                strictProps.getInternalIdentityTypes(),
                Set.of("SCOPE_internal:consent.manage"),
                FIXED_CLOCK,
                validator
        );

        Jwt jwt = fullInternalJwt(thumbprint);
        JwtAuthenticationToken auth = new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("SCOPE_internal:consent.manage"))
        );

        // Missing header denied in strict mode
        assertThat(strictManager.authorize(() -> auth, new RequestAuthorizationContext(new MockHttpServletRequest())).isGranted())
                .isFalse();

        // Matching header granted in strict mode
        MockHttpServletRequest matchingReq = new MockHttpServletRequest();
        matchingReq.addHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint);
        assertThat(strictManager.authorize(() -> auth, new RequestAuthorizationContext(matchingReq)).isGranted())
                .isTrue();

        // Mismatched header denied even when requireMtlsHeaderBinding=false
        OpenFinanceSecurityProperties optionalProps = new OpenFinanceSecurityProperties();
        optionalProps.setRequireMtlsHeaderBinding(false);
        JwtClaimAuthorizationManager optionalManager = new JwtClaimAuthorizationManager(
                optionalProps,
                optionalProps.getInternalAudience(),
                optionalProps.getInternalIdentityTypes(),
                Set.of("SCOPE_internal:consent.manage"),
                FIXED_CLOCK,
                validator
        );
        MockHttpServletRequest mismatchedReq = new MockHttpServletRequest();
        mismatchedReq.addHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, wrongThumbprint);
        assertThat(optionalManager.authorize(() -> auth, new RequestAuthorizationContext(mismatchedReq)).isGranted())
                .isFalse();
    }

    private Jwt jwtWithThumbprint(String thumbprint) {
        return Jwt.withTokenValue("mtls-bound-token")
                .header("alg", "RS256")
                .subject("tpp-01")
                .claim("cnf", Map.of("x5t#S256", thumbprint))
                .build();
    }

    private Jwt fullInternalJwt(String thumbprint) {
        OpenFinanceSecurityProperties defaults = new OpenFinanceSecurityProperties();
        return Jwt.withTokenValue("internal-mtls-jwt")
                .header("alg", "RS256")
                .issuer(defaults.getIssuer())
                .subject("operator-123")
                .audience(List.of(defaults.getInternalAudience()))
                .expiresAt(NOW.plusSeconds(300))
                .claim("scope", "internal:consent.manage")
                .claim("opf_identity_type", "INTERNAL_OPERATOR")
                .claim("client_id", "kong-gateway-client")
                .claim("cnf", Map.of("x5t#S256", thumbprint))
                .build();
    }
}
