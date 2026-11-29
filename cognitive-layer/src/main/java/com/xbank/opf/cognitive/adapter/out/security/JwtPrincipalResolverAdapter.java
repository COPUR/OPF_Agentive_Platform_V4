package com.xbank.opf.cognitive.adapter.out.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xbank.opf.cognitive.domain.port.out.PrincipalResolverPort;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Resolves the caller principal from JWT claims ({@code sub} / {@code client_id}) in
 * {@code Authorization: Bearer <jwt>} or {@code DPoP <jwt>} headers, while preserving
 * deterministic opaque-token fallback and anonymous handling.
 */
@Component
public class JwtPrincipalResolverAdapter implements PrincipalResolverPort {

    public static final String ANONYMOUS_PRINCIPAL = "anonymous-user";
    private static final int OPAQUE_HASH_PREFIX_LENGTH = 12;

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public JwtPrincipalResolverAdapter() {
        this(new ObjectMapper(), Clock.systemUTC());
    }

    public JwtPrincipalResolverAdapter(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    @Override
    public String resolvePrincipal(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return ANONYMOUS_PRINCIPAL;
        }

        String token = extractToken(authorizationHeader);
        if (token.isBlank()) {
            return ANONYMOUS_PRINCIPAL;
        }

        String[] segments = token.split("\\.", -1);
        if (segments.length == 3 && !segments[0].isBlank() && !segments[1].isBlank() && !segments[2].isBlank()) {
            String jwtPrincipal = parseJwtPrincipal(segments[1]);
            if (jwtPrincipal != null) {
                return jwtPrincipal;
            }
        }

        return "principal:" + sha256Prefix(token);
    }

    private String parseJwtPrincipal(String encodedPayload) {
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(encodedPayload);
            JsonNode payload = objectMapper.readTree(decoded);
            if (payload == null || !payload.isObject()) {
                return null;
            }

            if (payload.has("exp") && payload.get("exp").isNumber()) {
                Instant expiresAt = Instant.ofEpochSecond(payload.get("exp").asLong());
                if (!expiresAt.isAfter(Instant.now(clock))) {
                    throw new IllegalArgumentException("JWT bearer token has expired");
                }
            }

            String sub = textClaim(payload, "sub");
            if (sub != null) {
                return sub;
            }
            String clientId = textClaim(payload, "client_id");
            if (clientId != null) {
                return clientId;
            }
            return textClaim(payload, "azp");
        } catch (IllegalArgumentException exception) {
            if ("JWT bearer token has expired".equals(exception.getMessage())) {
                throw exception;
            }
            return null;
        } catch (Exception exception) {
            return null;
        }
    }

    private static String textClaim(JsonNode payload, String name) {
        JsonNode node = payload.get(name);
        if (node != null && node.isTextual()) {
            String trimmed = node.asText().trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }

    private static String extractToken(String authorizationHeader) {
        String trimmed = authorizationHeader.trim();
        if (trimmed.equalsIgnoreCase("Bearer") || trimmed.equalsIgnoreCase("DPoP")) {
            return "";
        }
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        if (trimmed.regionMatches(true, 0, "DPoP ", 0, 5)) {
            return trimmed.substring(5).trim();
        }
        return trimmed;
    }

    private static String sha256Prefix(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, OPAQUE_HASH_PREFIX_LENGTH);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", exception);
        }
    }
}
