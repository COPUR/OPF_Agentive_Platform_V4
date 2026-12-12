package com.xbank.opf.party.infrastructure.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OpenFinanceJwtAuthenticationConverterTest {

    @Test
    void convertsScopesRolesRealmAccessAndIdentityTypesAndPrefersUsername() {
        OpenFinanceSecurityProperties properties = new OpenFinanceSecurityProperties();
        OpenFinanceJwtAuthenticationConverter converter = new OpenFinanceJwtAuthenticationConverter(properties);

        Jwt jwt = Jwt.withTokenValue("token-1")
                .header("alg", "RS256")
                .subject("sub-123")
                .issuedAt(Instant.parse("2026-12-04T10:00:00Z"))
                .expiresAt(Instant.parse("2026-12-04T10:15:00Z"))
                .claim("scope", "accounts balances")
                .claim("roles", List.of("admin-reviewer", " "))
                .claim("realm_access", Map.of("roles", "opf operator"))
                .claim("opf_identity_type", List.of("internal-operator", " "))
                .claim("client_type", "agent fte")
                .claim("preferred_username", "alice.reviewer")
                .claim("client_id", "client-fallback")
                .build();

        AbstractAuthenticationToken auth = converter.convert(jwt);
        assertThat(auth.getName()).isEqualTo("alice.reviewer");
        assertThat(auth.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains(
                        "SCOPE_accounts",
                        "SCOPE_balances",
                        "ROLE_ADMIN_REVIEWER",
                        "ROLE_OPF_OPERATOR",
                        "IDENTITY_INTERNAL_OPERATOR",
                        "IDENTITY_AGENT_FTE"
                );
    }

    @Test
    void fallsBackToClientIdThenSubjectForPrincipalAndNormalizesEdgeValues() {
        OpenFinanceJwtAuthenticationConverter converter =
                new OpenFinanceJwtAuthenticationConverter(new OpenFinanceSecurityProperties());

        Jwt withClientId = Jwt.withTokenValue("token-2")
                .header("alg", "RS256")
                .subject("sub-456")
                .claim("preferred_username", "  ")
                .claim("client_id", "tpp-client-99")
                .claim("roles", "single-role")
                .build();
        AbstractAuthenticationToken authClient = converter.convert(withClientId);
        assertThat(authClient.getName()).isEqualTo("tpp-client-99");
        assertThat(authClient.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_SINGLE_ROLE");

        Jwt subjectOnly = Jwt.withTokenValue("token-3")
                .header("alg", "RS256")
                .subject("sub-789")
                .build();
        assertThat(converter.convert(subjectOnly).getName()).isEqualTo("sub-789");

        assertThat(OpenFinanceJwtAuthenticationConverter.normalize(null)).isEmpty();
        assertThat(OpenFinanceJwtAuthenticationConverter.normalize("  tpp/nebras-v4  ")).isEqualTo("TPP_NEBRAS_V4");
    }
}
