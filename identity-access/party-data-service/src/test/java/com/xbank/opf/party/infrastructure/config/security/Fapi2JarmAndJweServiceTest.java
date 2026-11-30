package com.xbank.opf.party.infrastructure.config.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.time.Instant;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class Fapi2JarmAndJweServiceTest {
    private final Fapi2JarmAndJweService svc = new Fapi2JarmAndJweService();

    @Test
    void pkceS256RoundTripAndRejection() {
        String verifier = "a".repeat(64);
        String challenge = svc.computePkceS256Challenge(verifier);
        assertTrue(svc.verifyPkceS256(verifier, challenge));
        assertFalse(svc.verifyPkceS256("b".repeat(64), challenge));
        assertFalse(svc.verifyPkceS256("too-short", challenge));
    }

    @Test
    void jarmSignVerifyChecksSignatureAudienceAndExpiry() {
        KeyPair kp = svc.generateEphemeralRsaKeyPair();
        Instant now = Instant.parse("2026-11-30T10:00:00Z");
        String jwt = svc.signJarmResponse(
                new Fapi2JarmAndJweService.JarmClaims(
                        "https://auth.xbank.internal", "tpp-client-01", "st-99", "code-abc", now.plusSeconds(120).getEpochSecond()),
                kp.getPrivate());

        assertTrue(svc.verifyJarmResponse(jwt, kp.getPublic(), "tpp-client-01", now));
        assertFalse(svc.verifyJarmResponse(jwt, kp.getPublic(), "wrong-client", now));
        assertFalse(svc.verifyJarmResponse(jwt, kp.getPublic(), "tpp-client-01", now.plusSeconds(300)));
        assertFalse(svc.verifyJarmResponse(jwt + "tamper", kp.getPublic(), "tpp-client-01", now));
    }

    @Test
    void jweA256GcmEncryptDecryptAndTamperDetection() {
        SecretKey key = svc.generateA256GcmKey();
        String payload = "{\"consentId\":\"c-123\",\"status\":\"AUTHORISED\"}";
        String compact = svc.encryptJwePayload(payload, key);
        assertEquals(5, compact.split("\\.", -1).length);
        assertEquals(payload, svc.decryptJwePayload(compact, key));

        String[] parts = compact.split("\\.", -1);
        parts[3] = parts[3].substring(0, parts[3].length() - 2) + "AA";
        String tampered = String.join(".", parts);
        assertThrows(SecurityException.class, () -> svc.decryptJwePayload(tampered, key));
    }
}
