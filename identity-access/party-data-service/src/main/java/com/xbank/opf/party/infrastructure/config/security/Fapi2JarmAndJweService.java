package com.xbank.opf.party.infrastructure.config.security;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * FAPI 2.0 cryptographic helper covering:
 * - RFC 7636 PKCE S256 challenge/verifier validation
 * - JARM (JWT Secured Authorization Response Mode) signed response generation & verification
 * - Compact AES-256-GCM JWE payload encryption/decryption for external FAPI2 legs
 */
@Service
public class Fapi2JarmAndJweService {
    private static final Base64.Encoder B64U = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64U_DEC = Base64.getUrlDecoder();
    private static final SecureRandom RNG = new SecureRandom();
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    public record JarmClaims(String iss, String aud, String state, String code, long expEpochSeconds) {}

    public String computePkceS256Challenge(String codeVerifier) {
        if (codeVerifier == null || codeVerifier.length() < 43 || codeVerifier.length() > 128) {
            throw new IllegalArgumentException("RFC 7636 code_verifier must be 43..128 characters");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return B64U.encodeToString(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public boolean verifyPkceS256(String codeVerifier, String expectedChallenge) {
        if (expectedChallenge == null || expectedChallenge.isBlank()) {
            return false;
        }
        try {
            String actual = computePkceS256Challenge(codeVerifier);
            return MessageDigest.isEqual(
                    actual.getBytes(StandardCharsets.US_ASCII),
                    expectedChallenge.getBytes(StandardCharsets.US_ASCII));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public KeyPair generateEphemeralRsaKeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("RSA keygen failed", ex);
        }
    }

    public String signJarmResponse(JarmClaims claims, PrivateKey signingKey) {
        String headerJson = "{\"alg\":\"RS256\",\"typ\":\"oauth-authz-resp+jwt\"}";
        String payloadJson = String.format(
                "{\"iss\":\"%s\",\"aud\":\"%s\",\"state\":\"%s\",\"code\":\"%s\",\"exp\":%d}",
                escape(claims.iss()), escape(claims.aud()), escape(claims.state()),
                escape(claims.code()), claims.expEpochSeconds());
        String signingInput = B64U.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "." + B64U.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        try {
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initSign(signingKey);
            sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + B64U.encodeToString(sig.sign());
        } catch (Exception ex) {
            throw new IllegalStateException("JARM signing failed", ex);
        }
    }

    public boolean verifyJarmResponse(String jwt, PublicKey verificationKey, String expectedAud, Instant now) {
        if (jwt == null) {
            return false;
        }
        String[] parts = jwt.split("\\.");
        if (parts.length != 3) {
            return false;
        }
        try {
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(verificationKey);
            sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!sig.verify(B64U_DEC.decode(parts[2]))) {
                return false;
            }
            String payload = new String(B64U_DEC.decode(parts[1]), StandardCharsets.UTF_8);
            if (!payload.contains("\"aud\":\"" + escape(expectedAud) + "\"")) {
                return false;
            }
            int idx = payload.indexOf("\"exp\":");
            if (idx < 0) {
                return false;
            }
            String num = payload.substring(idx + 6).replaceAll("[^0-9].*$", "");
            long exp = Long.parseLong(num);
            return exp > now.getEpochSecond();
        } catch (Exception ex) {
            return false;
        }
    }

    public SecretKey generateA256GcmKey() {
        byte[] raw = new byte[32];
        RNG.nextBytes(raw);
        return new SecretKeySpec(raw, "AES");
    }

    public String encryptJwePayload(String plaintextJson, SecretKey key) {
        try {
            String protectedHeader = B64U.encodeToString(
                    "{\"alg\":\"dir\",\"enc\":\"A256GCM\"}".getBytes(StandardCharsets.UTF_8));
            byte[] iv = new byte[GCM_IV_BYTES];
            RNG.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(protectedHeader.getBytes(StandardCharsets.US_ASCII));
            byte[] ctWithTag = cipher.doFinal(plaintextJson.getBytes(StandardCharsets.UTF_8));
            int ctLen = ctWithTag.length - 16;
            byte[] ct = new byte[ctLen];
            byte[] tag = new byte[16];
            System.arraycopy(ctWithTag, 0, ct, 0, ctLen);
            System.arraycopy(ctWithTag, ctLen, tag, 0, 16);
            return protectedHeader + ".." + B64U.encodeToString(iv) + "." + B64U.encodeToString(ct) + "." + B64U.encodeToString(tag);
        } catch (Exception ex) {
            throw new IllegalStateException("JWE encryption failed", ex);
        }
    }

    public String decryptJwePayload(String compactJwe, SecretKey key) {
        String[] parts = compactJwe == null ? new String[0] : compactJwe.split("\\.", -1);
        if (parts.length != 5) {
            throw new IllegalArgumentException("Malformed compact JWE");
        }
        try {
            byte[] iv = B64U_DEC.decode(parts[2]);
            byte[] ct = B64U_DEC.decode(parts[3]);
            byte[] tag = B64U_DEC.decode(parts[4]);
            byte[] ctWithTag = new byte[ct.length + tag.length];
            System.arraycopy(ct, 0, ctWithTag, 0, ct.length);
            System.arraycopy(tag, 0, ctWithTag, ct.length, tag.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(parts[0].getBytes(StandardCharsets.US_ASCII));
            return new String(cipher.doFinal(ctWithTag), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new SecurityException("JWE decryption or authentication failed", ex);
        }
    }

    public Map<String, String> buildSandboxPkceDescriptor(String clientId) {
        byte[] raw = new byte[32];
        RNG.nextBytes(raw);
        String verifier = B64U.encodeToString(raw);
        return Map.of(
                "clientId", clientId,
                "codeChallengeMethod", "S256",
                "codeChallenge", computePkceS256Challenge(verifier),
                "responseMode", "jwt",
                "jweAlg", "dir",
                "jweEnc", "A256GCM");
    }

    private static String escape(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
