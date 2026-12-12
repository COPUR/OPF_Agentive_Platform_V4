package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class JwtClaimAuthorizationManagerTest {
    private static final Instant NOW = Instant.parse("2026-07-02T08:00:00Z");

    private final OpenFinanceSecurityProperties properties = new OpenFinanceSecurityProperties();
    private final JwtClaimAuthorizationManager manager = new JwtClaimAuthorizationManager(
            properties,
            properties.getInternalAudience(),
            properties.getInternalIdentityTypes(),
            Set.of("SCOPE_internal:consent.manage"),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void grantsBoundInternalTokenWithExpectedIssuerAudienceScopeAndIdentity() {
        assertThat(manager.authorize(() -> authentication(validToken()), null).isGranted()).isTrue();
    }

    @Test
    void deniesTokenFromUnexpectedIssuer() {
        Jwt jwt = tokenBuilder()
                .issuer("https://unexpected-idp.example.test")
                .build();

        assertThat(manager.authorize(() -> authentication(jwt), null).isGranted()).isFalse();
    }

    @Test
    void deniesExpiredToken() {
        Jwt jwt = tokenBuilder()
                .expiresAt(NOW.minusSeconds(1))
                .build();

        assertThat(manager.authorize(() -> authentication(jwt), null).isGranted()).isFalse();
    }

    @Test
    void deniesTokenWithoutClientConfirmationBinding() {
        Jwt jwt = tokenBuilder()
                .claims(claims -> claims.remove("cnf"))
                .build();

        assertThat(manager.authorize(() -> authentication(jwt), null).isGranted()).isFalse();
    }

    @Test
    void deniesTokenMissingRequiredAudience() {
        Jwt jwt = tokenBuilder()
                .audience(List.of("opf-open-finance-api"))
                .build();

        assertThat(manager.authorize(() -> authentication(jwt), null).isGranted()).isFalse();
    }

    @Test
    void jwtDecoderFailsClosedWhenNoIssuerOrJwkSetIsConfigured() {
        ApiSecurityConfig config = new ApiSecurityConfig();
        JwtDecoder decoder = config.jwtDecoder(
                new ApiSecurityConfig.SecurityPropertiesBinding(),
                new OAuth2ResourceServerProperties()
        );

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> decoder.decode("opaque-token"))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("JWT decoder is not configured");
    }

    private Jwt validToken() {
        return tokenBuilder().build();
    }

    private Jwt.Builder tokenBuilder() {
        return Jwt.withTokenValue("jwt-token")
                .header("alg", "none")
                .issuer(properties.getIssuer())
                .subject("operator-123")
                .audience(List.of(properties.getInternalAudience()))
                .expiresAt(NOW.plusSeconds(600))
                .claim("scope", "internal:consent.manage")
                .claim("opf_identity_type", "INTERNAL_OPERATOR")
                .claim("client_id", "identity-access")
                .claim("cnf", Map.of("x5t#S256", "thumbprint"));
    }

    private JwtAuthenticationToken authentication(Jwt jwt) {
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("SCOPE_internal:consent.manage")));
    }
}
