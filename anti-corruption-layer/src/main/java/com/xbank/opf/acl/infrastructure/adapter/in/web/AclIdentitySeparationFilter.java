package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xbank.opf.acl.domain.model.AclIdentityFamily;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Enforces identity separation on internal BaaS Anti-Corruption Layer endpoints (/internal/acl/v4/**).
 * External TPP and CUSTOMER identities are always rejected fail-closed; only LFI, INTERNAL_OPERATOR,
 * and AGENT_FTE service identities are permitted.
 */
@Component
public class AclIdentitySeparationFilter extends OncePerRequestFilter {

    public static final String IDENTITY_TYPE_HEADER = "X-OPF-Identity-Type";
    public static final String VERIFIED_IDENTITY_ATTRIBUTE = "opf.acl.identityFamily";
    public static final String REQUIRED_AUDIENCE = "opf-internal-api";

    private static final List<String> IDENTITY_CLAIM_NAMES = List.of("opf_identity_type", "identity_type", "client_type");

    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public AclIdentitySeparationFilter() {
        this(new ObjectMapper(), Clock.systemUTC());
    }

    public AclIdentitySeparationFilter(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !path.startsWith("/internal/acl/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");
        String identityHeader = request.getHeader(IDENTITY_TYPE_HEADER);

        if ((authHeader == null || authHeader.isBlank()) && (identityHeader == null || identityHeader.isBlank())) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "ACL_IDENTITY_REQUIRED",
                    "Internal ACL requires LFI, INTERNAL_OPERATOR, or AGENT_FTE identity");
            return;
        }

        Optional<JwtClaims> jwtClaims = parseJwt(authHeader);
        if (authHeader != null && !authHeader.isBlank() && jwtClaims.isEmpty()) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "ACL_INVALID_TOKEN",
                    "Bearer token is malformed or expired");
            return;
        }

        Optional<AclIdentityFamily> headerFamily = AclIdentityFamily.parse(identityHeader);
        if (identityHeader != null && !identityHeader.isBlank() && headerFamily.isEmpty()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "ACL_UNKNOWN_IDENTITY_FAMILY",
                    "Unsupported X-OPF-Identity-Type header");
            return;
        }

        Optional<AclIdentityFamily> jwtFamily = jwtClaims.flatMap(JwtClaims::family);
        if (jwtFamily.isPresent() && headerFamily.isPresent() && jwtFamily.get() != headerFamily.get()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "ACL_IDENTITY_SPOOFING_DETECTED",
                    "X-OPF-Identity-Type header conflicts with JWT identity claim");
            return;
        }

        AclIdentityFamily resolved = jwtFamily.or(() -> headerFamily).orElse(null);
        if (resolved == null || !resolved.isPermittedForInternalAcl()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "ACL_IDENTITY_SEPARATION_VIOLATION",
                    "Identity family " + (resolved == null ? "MISSING" : resolved.name())
                            + " is forbidden from invoking internal BaaS ACL endpoints");
            return;
        }

        if (jwtClaims.isPresent() && !jwtClaims.get().audiences().isEmpty()
                && !jwtClaims.get().audiences().contains(REQUIRED_AUDIENCE)) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "ACL_AUDIENCE_MISMATCH",
                    "Token audience must include " + REQUIRED_AUDIENCE);
            return;
        }

        request.setAttribute(VERIFIED_IDENTITY_ATTRIBUTE, resolved);
        filterChain.doFilter(request, response);
    }

    private Optional<JwtClaims> parseJwt(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return Optional.empty();
        }
        String token = authorizationHeader.trim();
        if (token.regionMatches(true, 0, "Bearer ", 0, 7)) {
            token = token.substring(7).trim();
        } else if (token.regionMatches(true, 0, "DPoP ", 0, 5)) {
            token = token.substring(5).trim();
        }
        String[] segments = token.split("\\.", -1);
        if (segments.length != 3 || segments[0].isBlank() || segments[1].isBlank() || segments[2].isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode payload = objectMapper.readTree(Base64.getUrlDecoder().decode(segments[1]));
            if (payload == null || !payload.isObject()) {
                return Optional.empty();
            }
            if (payload.has("exp") && payload.get("exp").isNumber()) {
                if (!Instant.ofEpochSecond(payload.get("exp").asLong()).isAfter(Instant.now(clock))) {
                    return Optional.empty();
                }
            }
            Optional<AclIdentityFamily> family = Optional.empty();
            for (String claimName : IDENTITY_CLAIM_NAMES) {
                JsonNode node = payload.get(claimName);
                if (node != null && node.isTextual()) {
                    family = AclIdentityFamily.parse(node.asText());
                    if (family.isPresent()) {
                        break;
                    }
                }
            }
            return Optional.of(new JwtClaims(family, extractAudiences(payload.get("aud"))));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    private static Set<String> extractAudiences(JsonNode audNode) {
        if (audNode == null || audNode.isNull()) {
            return Set.of();
        }
        if (audNode.isTextual() && !audNode.asText().isBlank()) {
            return Set.of(audNode.asText().trim());
        }
        if (audNode.isArray()) {
            Set<String> result = new LinkedHashSet<>();
            for (JsonNode item : audNode) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    result.add(item.asText().trim());
                }
            }
            return Set.copyOf(result);
        }
        return Set.of();
    }

    private static void reject(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }

    private record JwtClaims(Optional<AclIdentityFamily> family, Set<String> audiences) {
    }
}
