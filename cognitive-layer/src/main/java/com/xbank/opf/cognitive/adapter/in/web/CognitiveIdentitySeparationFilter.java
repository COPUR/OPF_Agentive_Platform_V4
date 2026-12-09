package com.xbank.opf.cognitive.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xbank.opf.cognitive.domain.model.CallerIdentity;
import com.xbank.opf.cognitive.domain.model.IdentityFamily;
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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Enforces TPP, LFI, CUSTOMER, INTERNAL_OPERATOR, and AGENT_FTE identity separation
 * at the cognitive-layer HTTP boundary (fail-closed).
 */
@Component
public class CognitiveIdentitySeparationFilter extends OncePerRequestFilter {

    public static final String IDENTITY_TYPE_HEADER = "X-OPF-Identity-Type";
    public static final String CALLER_IDENTITY_ATTRIBUTE = "opf.callerIdentity";

    private static final List<String> IDENTITY_CLAIM_NAMES = List.of("opf_identity_type", "identity_type", "client_type");
    private static final Set<IdentityFamily> OPEN_FINANCE_ALLOWED = Set.of(IdentityFamily.TPP, IdentityFamily.CUSTOMER);
    private static final Set<IdentityFamily> DEVELOPER_PORTAL_ALLOWED = Set.of(IdentityFamily.TPP);
    private static final Set<IdentityFamily> AI_INTENT_ALLOWED = Set.of(IdentityFamily.AGENT_FTE, IdentityFamily.INTERNAL_OPERATOR);

    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public CognitiveIdentitySeparationFilter() {
        this(new ObjectMapper(), Clock.systemUTC());
    }

    public CognitiveIdentitySeparationFilter(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null
                || path.equals("/error")
                || path.equals("/actuator/health")
                || path.startsWith("/actuator/health/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        RoutePolicy policy = resolvePolicy(request.getRequestURI());
        String authHeader = request.getHeader("Authorization");
        String identityHeader = request.getHeader(IDENTITY_TYPE_HEADER);

        if ((authHeader == null || authHeader.isBlank()) && (identityHeader == null || identityHeader.isBlank())) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "IDENTITY_REQUIRED",
                    "Authenticated caller identity is required");
            return;
        }

        Optional<JwtIdentityPayload> jwtPayload = parseJwtPayload(authHeader);
        if (authHeader != null && !authHeader.isBlank() && jwtPayload.isEmpty()) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "INVALID_TOKEN",
                    "Bearer or DPoP token is malformed or expired");
            return;
        }

        Optional<IdentityFamily> headerFamily = IdentityFamily.parse(identityHeader);
        if (identityHeader != null && !identityHeader.isBlank() && headerFamily.isEmpty()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "UNKNOWN_IDENTITY_FAMILY",
                    "Unsupported X-OPF-Identity-Type header value");
            return;
        }

        Optional<IdentityFamily> jwtFamily = jwtPayload.flatMap(JwtIdentityPayload::family);
        if (jwtFamily.isPresent() && headerFamily.isPresent() && jwtFamily.get() != headerFamily.get()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "IDENTITY_SPOOFING_DETECTED",
                    "Gateway identity header does not match JWT opf_identity_type claim");
            return;
        }

        IdentityFamily resolvedFamily = jwtFamily.or(() -> headerFamily).orElse(null);
        if (resolvedFamily == null) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "IDENTITY_FAMILY_MISSING",
                    "Caller identity family claim or verified header is required");
            return;
        }

        if (!policy.allowedFamilies().contains(resolvedFamily)) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "IDENTITY_SEPARATION_VIOLATION",
                    "Identity family " + resolvedFamily + " is not permitted for " + request.getRequestURI());
            return;
        }

        if (jwtPayload.isPresent() && !jwtPayload.get().audiences().isEmpty()
                && !jwtPayload.get().audiences().contains(policy.requiredAudience())) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "AUDIENCE_MISMATCH",
                    "Token audience is not permitted for " + request.getRequestURI());
            return;
        }

        String principal = jwtPayload.map(JwtIdentityPayload::principal).orElse("gateway:" + resolvedFamily.name());
        request.setAttribute(CALLER_IDENTITY_ATTRIBUTE,
                new CallerIdentity(principal, resolvedFamily, policy.requiredAudience()));
        filterChain.doFilter(request, response);
    }

    private RoutePolicy resolvePolicy(String path) {
        if (path != null && path.startsWith("/open-banking/v3.1/")) {
            return new RoutePolicy(OPEN_FINANCE_ALLOWED, "opf-open-finance-api");
        }
        if (path != null && path.startsWith("/souq/tpps")) {
            return new RoutePolicy(DEVELOPER_PORTAL_ALLOWED, "opf-developer-api");
        }
        return new RoutePolicy(AI_INTENT_ALLOWED, "opf-internal-api");
    }

    private Optional<JwtIdentityPayload> parseJwtPayload(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return Optional.empty();
        }
        String token = extractToken(authorizationHeader);
        String[] segments = token.split("\\.", -1);
        if (segments.length != 3 || segments[0].isBlank() || segments[1].isBlank() || segments[2].isBlank()) {
            return Optional.empty();
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(segments[1]);
            JsonNode payload = objectMapper.readTree(decoded);
            if (payload == null || !payload.isObject()) {
                return Optional.empty();
            }
            if (payload.has("exp") && payload.get("exp").isNumber()) {
                Instant expiresAt = Instant.ofEpochSecond(payload.get("exp").asLong());
                if (!expiresAt.isAfter(Instant.now(clock))) {
                    return Optional.empty();
                }
            }
            Optional<IdentityFamily> family = Optional.empty();
            for (String claimName : IDENTITY_CLAIM_NAMES) {
                JsonNode claim = payload.get(claimName);
                if (claim != null && claim.isTextual()) {
                    family = IdentityFamily.parse(claim.asText());
                    if (family.isPresent()) {
                        break;
                    }
                }
            }
            String principal = firstText(payload, "sub", "client_id", "azp");
            Set<String> audiences = extractAudiences(payload.get("aud"));
            return Optional.of(new JwtIdentityPayload(
                    principal == null ? "unknown-principal" : principal,
                    family,
                    audiences
            ));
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
            java.util.LinkedHashSet<String> values = new java.util.LinkedHashSet<>();
            for (JsonNode item : audNode) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    values.add(item.asText().trim());
                }
            }
            return Set.copyOf(values);
        }
        return Set.of();
    }

    private static String firstText(JsonNode payload, String... names) {
        for (String name : names) {
            JsonNode node = payload.get(name);
            if (node != null && node.isTextual() && !node.asText().isBlank()) {
                return node.asText().trim();
            }
        }
        return null;
    }

    private static String extractToken(String authorizationHeader) {
        String trimmed = authorizationHeader.trim();
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        if (trimmed.regionMatches(true, 0, "DPoP ", 0, 5)) {
            return trimmed.substring(5).trim();
        }
        return trimmed;
    }

    private static void reject(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }

    private record RoutePolicy(Set<IdentityFamily> allowedFamilies, String requiredAudience) {
    }

    private record JwtIdentityPayload(String principal, Optional<IdentityFamily> family, Set<String> audiences) {
    }
}
