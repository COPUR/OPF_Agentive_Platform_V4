package com.xbank.opf.patterns.fte.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xbank.opf.patterns.fte.identity.domain.FteIdentityFamily;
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
 * Enforces identity separation and HITL separation of duties for Agent-FTE HTTP & WebSocket endpoints:
 * - /api/fte/scrum/{workflowId}/approve: INTERNAL_OPERATOR ONLY (prevents AGENT_FTE self-approval).
 * - /api/fte/** and /ws/agent-fte: INTERNAL_OPERATOR and AGENT_FTE only (blocks TPP, LFI, CUSTOMER).
 */
@Component
public class FteIdentitySeparationFilter extends OncePerRequestFilter {

    public static final String IDENTITY_TYPE_HEADER = "X-OPF-Identity-Type";
    public static final String VERIFIED_IDENTITY_ATTRIBUTE = "opf.fte.identityFamily";
    public static final String REQUIRED_AUDIENCE = "opf-internal-api";

    private static final List<String> IDENTITY_CLAIM_NAMES = List.of("opf_identity_type", "identity_type", "client_type");

    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public FteIdentitySeparationFilter() {
        this(new ObjectMapper(), Clock.systemUTC());
    }

    public FteIdentitySeparationFilter(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null) {
            return true;
        }
        return !path.startsWith("/api/fte") && !path.startsWith("/ws/agent-fte");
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
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "FTE_IDENTITY_REQUIRED",
                    "Authenticated internal operator or Agent-FTE identity is required");
            return;
        }

        Optional<JwtClaims> jwtClaims = parseJwt(authHeader);
        if (authHeader != null && !authHeader.isBlank() && jwtClaims.isEmpty()) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "FTE_INVALID_TOKEN",
                    "Bearer token is malformed or expired");
            return;
        }

        Optional<FteIdentityFamily> headerFamily = FteIdentityFamily.parse(identityHeader);
        if (identityHeader != null && !identityHeader.isBlank() && headerFamily.isEmpty()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "FTE_UNKNOWN_IDENTITY_FAMILY",
                    "Unsupported X-OPF-Identity-Type header");
            return;
        }

        Optional<FteIdentityFamily> jwtFamily = jwtClaims.flatMap(JwtClaims::family);
        if (jwtFamily.isPresent() && headerFamily.isPresent() && jwtFamily.get() != headerFamily.get()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "FTE_IDENTITY_SPOOFING_DETECTED",
                    "X-OPF-Identity-Type header conflicts with JWT identity claim");
            return;
        }

        FteIdentityFamily resolved = jwtFamily.or(() -> headerFamily).orElse(null);
        if (resolved == null) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "FTE_IDENTITY_FAMILY_MISSING",
                    "Caller identity family claim or verified header is required");
            return;
        }

        String path = request.getRequestURI();
        boolean isHitlApproval = path.startsWith("/api/fte/scrum/") && path.endsWith("/approve");
        if (isHitlApproval && !resolved.canApproveHitlGate()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "HITL_SEPARATION_OF_DUTIES_VIOLATION",
                    "Only INTERNAL_OPERATOR may approve HITL gates; " + resolved + " is forbidden");
            return;
        }

        if (!isHitlApproval && !resolved.canInvokeAgentExecution()) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "FTE_IDENTITY_SEPARATION_VIOLATION",
                    "Identity family " + resolved + " is forbidden from Agent-FTE endpoints");
            return;
        }

        if (jwtClaims.isPresent() && !jwtClaims.get().audiences().isEmpty()
                && !jwtClaims.get().audiences().contains(REQUIRED_AUDIENCE)) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, "FTE_AUDIENCE_MISMATCH",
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
            Optional<FteIdentityFamily> family = Optional.empty();
            for (String claimName : IDENTITY_CLAIM_NAMES) {
                JsonNode node = payload.get(claimName);
                if (node != null && node.isTextual()) {
                    family = FteIdentityFamily.parse(node.asText());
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

    private record JwtClaims(Optional<FteIdentityFamily> family, Set<String> audiences) {
    }
}
