package com.xbank.opf.cognitive.adapter.out.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtPrincipalResolverAdapterTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final JwtPrincipalResolverAdapter resolver = new JwtPrincipalResolverAdapter(
            new ObjectMapper(),
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
    );

    @Test
    void returnsAnonymousWhenHeaderIsNullBlankOrEmptyBearer() {
        assertEquals("anonymous-user", resolver.resolvePrincipal(null));
        assertEquals("anonymous-user", resolver.resolvePrincipal("   "));
        assertEquals("anonymous-user", resolver.resolvePrincipal("Bearer   "));
        assertEquals("anonymous-user", resolver.resolvePrincipal("DPoP   "));
    }

    @Test
    void extractsVerifiedSubClaimFromBearerAndDpopJwt() {
        long futureExp = FIXED_NOW.plusSeconds(300).getEpochSecond();
        String jwt = encodeJwt("{\"sub\":\"customer-9001\",\"client_id\":\"tpp-alpha\",\"exp\":" + futureExp + "}");

        assertEquals("customer-9001", resolver.resolvePrincipal("Bearer " + jwt));
        assertEquals("customer-9001", resolver.resolvePrincipal("DPoP " + jwt));
        assertEquals("customer-9001", resolver.resolvePrincipal(jwt));
    }

    @Test
    void fallsBackToClientIdOrAzpWhenSubIsAbsent() {
        String clientJwt = encodeJwt("{\"client_id\":\"tpp-nebras-01\"}");
        String azpJwt = encodeJwt("{\"azp\":\"lfi-gateway-02\"}");

        assertEquals("tpp-nebras-01", resolver.resolvePrincipal("Bearer " + clientJwt));
        assertEquals("lfi-gateway-02", resolver.resolvePrincipal("Bearer " + azpJwt));
    }

    @Test
    void rejectsExpiredJwtToken() {
        long pastExp = FIXED_NOW.minusSeconds(10).getEpochSecond();
        String expiredJwt = encodeJwt("{\"sub\":\"customer-expired\",\"exp\":" + pastExp + "}");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolvePrincipal("Bearer " + expiredJwt)
        );
        assertEquals("JWT bearer token has expired", exception.getMessage());
    }

    @Test
    void computesDeterministicPrincipalHashForOpaqueOrClaimlessTokens() {
        String p1 = resolver.resolvePrincipal("Bearer opaque-token-A");
        String p2 = resolver.resolvePrincipal("Bearer opaque-token-A");
        String p3 = resolver.resolvePrincipal("Bearer opaque-token-B");
        String malformedThreePart = resolver.resolvePrincipal("Bearer not.valid-base64-!!!.sig");
        String claimlessJwt = resolver.resolvePrincipal("Bearer " + encodeJwt("{\"scope\":\"accounts\"}"));
        String nonObjectJwt = resolver.resolvePrincipal("Bearer " + encodeJwt("[1,2,3]"));

        assertEquals(p1, p2);
        assertNotEquals(p1, p3);
        assertTrue(p1.matches("principal:[0-9a-f]{12}"));
        assertTrue(malformedThreePart.matches("principal:[0-9a-f]{12}"));
        assertTrue(claimlessJwt.matches("principal:[0-9a-f]{12}"));
        assertTrue(nonObjectJwt.matches("principal:[0-9a-f]{12}"));
    }

    private static String encodeJwt(String payloadJson) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }
}
