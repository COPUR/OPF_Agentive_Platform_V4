package com.xbank.opf.party.infrastructure.config.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

final class OpenFinanceJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final OpenFinanceSecurityProperties properties;
    private final JwtGrantedAuthoritiesConverter scopeConverter = new JwtGrantedAuthoritiesConverter();

    OpenFinanceJwtAuthenticationConverter(OpenFinanceSecurityProperties properties) {
        this.properties = properties;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        Collection<GrantedAuthority> scopeAuthorities = scopeConverter.convert(jwt);
        if (scopeAuthorities != null) {
            authorities.addAll(scopeAuthorities);
        }
        addRoleAuthorities(jwt, authorities);
        identityTypes(jwt).stream()
                .map(identityType -> new SimpleGrantedAuthority("IDENTITY_" + identityType))
                .forEach(authorities::add);
        return new JwtAuthenticationToken(jwt, authorities, principalName(jwt));
    }

    private void addRoleAuthorities(Jwt jwt, Set<GrantedAuthority> authorities) {
        addAuthoritiesFromClaim(jwt.getClaim("roles"), "ROLE_", authorities);
        Object realmAccess = jwt.getClaim("realm_access");
        if (realmAccess instanceof Map<?, ?> realmAccessMap) {
            addAuthoritiesFromClaim(realmAccessMap.get("roles"), "ROLE_", authorities);
        }
    }

    private void addAuthoritiesFromClaim(Object claim, String prefix, Set<GrantedAuthority> authorities) {
        if (claim instanceof Collection<?> values) {
            values.stream()
                    .map(Object::toString)
                    .map(OpenFinanceJwtAuthenticationConverter::normalize)
                    .filter(value -> !value.isBlank())
                    .map(value -> new SimpleGrantedAuthority(prefix + value))
                    .forEach(authorities::add);
            return;
        }
        if (claim instanceof String value && !value.isBlank()) {
            authorities.add(new SimpleGrantedAuthority(prefix + normalize(value)));
        }
    }

    private Set<String> identityTypes(Jwt jwt) {
        Set<String> identityTypes = new LinkedHashSet<>();
        for (String claimName : properties.getIdentityTypeClaimNames()) {
            Object claim = jwt.getClaim(claimName);
            if (claim instanceof Collection<?> values) {
                values.stream()
                        .map(Object::toString)
                        .map(OpenFinanceJwtAuthenticationConverter::normalize)
                        .filter(value -> !value.isBlank())
                        .forEach(identityTypes::add);
            } else if (claim instanceof String value && !value.isBlank()) {
                identityTypes.add(normalize(value));
            }
        }
        return identityTypes;
    }

    private String principalName(Jwt jwt) {
        String preferredUsername = jwt.getClaimAsString("preferred_username");
        if (preferredUsername != null && !preferredUsername.isBlank()) {
            return preferredUsername;
        }
        String clientId = jwt.getClaimAsString("client_id");
        if (clientId != null && !clientId.isBlank()) {
            return clientId;
        }
        return jwt.getSubject();
    }

    static String normalize(String value) {
        return value == null
                ? ""
                : value.trim()
                        .toUpperCase()
                        .replaceAll("[^A-Z0-9]+", "_")
                        .replaceAll("^_+|_+$", "");
    }
}
