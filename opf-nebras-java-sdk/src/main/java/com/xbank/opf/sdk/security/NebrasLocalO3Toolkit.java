package com.xbank.opf.sdk.security;

import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PSSParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure Java 25 Nebras TPP local O3 cryptographic toolkit replacing deprecated hosted O3 Utility calls
 * (Prepare Encrypted PII, Prepare PAR Request Object JWT, Prepare private_key_jwt Client Assertion).
 */
public final class NebrasLocalO3Toolkit {

    private static final Base64.Encoder B64U = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64U_DEC = Base64.getUrlDecoder();
    private static final SecureRandom RNG = new SecureRandom();
    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final PSSParameterSpec PS256_SPEC =
            new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1);
    private static final OAEPParameterSpec RSA_OAEP_256_SPEC =
            new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);

    private NebrasLocalO3Toolkit() {
    }

    public record PiiRequest(
            String clientId,
            String issuer,
            String signingKid,
            String lfiEncryptionKid,
            String creditorIban,
            String userName,
            String tradingName,
            String creditorName,
            String paymentContextCode,
            int ttlSeconds
    ) {
    }

    public record VerifiedPiiPayload(
            String clientId,
            String audience,
            String creditorIban,
            String userName,
            String tradingName,
            long issuedAt,
            long expiresAt
    ) {
    }

    public record ParRequestObjectRequest(
            String clientId,
            String issuer,
            String signingKid,
            String redirectUri,
            String scope,
            String responseType,
            String consentId,
            String encryptedPiiJwe,
            String creditorIban,
            String userName,
            String tradingName,
            String pkceCodeChallenge,
            String state,
            String nonce,
            int ttlSeconds
    ) {
    }

    public record ClientAssertionRequest(
            String clientId,
            String issuer,
            String signingKid,
            int ttlSeconds
    ) {
    }

    public static KeyPair generateRsa2048KeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("RSA-2048 keygen unavailable", ex);
        }
    }

    public static boolean isValidUaeIban(String rawIban) {
        if (rawIban == null) {
            return false;
        }
        String iban = rawIban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        if (iban.length() != 23 || !iban.startsWith("AE")) {
            return false;
        }
        for (int i = 2; i < iban.length(); i++) {
            if (!Character.isDigit(iban.charAt(i))) {
                return false;
            }
        }
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        StringBuilder numeric = new StringBuilder(rearranged.length() + 4);
        for (int i = 0; i < rearranged.length(); i++) {
            char c = rearranged.charAt(i);
            numeric.append(c >= 'A' && c <= 'Z' ? (c - 'A' + 10) : (c - '0'));
        }
        return new BigInteger(numeric.toString()).mod(NINETY_SEVEN).intValue() == 1;
    }

    public static String computePkceS256Challenge(String codeVerifier) {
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

    public static String prepareEncryptedPii(
            PiiRequest req,
            PrivateKey tppSigningKey,
            PublicKey lfiEncryptionKey,
            Instant now
    ) {
        Objects.requireNonNull(req, "req is required");
        Objects.requireNonNull(tppSigningKey, "tppSigningKey is required");
        Objects.requireNonNull(lfiEncryptionKey, "lfiEncryptionKey is required");
        Objects.requireNonNull(now, "now is required");
        requireNonBlank(req.clientId(), "clientId");
        requireHttps(req.issuer(), "issuer");
        requireNonBlank(req.signingKid(), "signingKid");
        requireNonBlank(req.lfiEncryptionKid(), "lfiEncryptionKid");
        if (!isValidUaeIban(req.creditorIban())) {
            throw new IllegalArgumentException("creditorIban must be a valid ISO 13616 Mod-97 UAE IBAN");
        }
        requireNonBlank(req.userName(), "userName");
        requireNonBlank(req.tradingName(), "tradingName");
        requireTtl(req.ttlSeconds());

        String normalizedIban = req.creditorIban().replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        long iat = now.getEpochSecond();
        long exp = iat + req.ttlSeconds();
        String payload = "{"
                + "\"iss\":\"" + escape(req.clientId()) + "\","
                + "\"aud\":\"" + escape(req.issuer()) + "\","
                + "\"iat\":" + iat + ","
                + "\"nbf\":" + iat + ","
                + "\"exp\":" + exp + ","
                + "\"jti\":\"" + UUID.randomUUID() + "\","
                + "\"Initiation\":{"
                + "\"CreditorAccount\":{"
                + "\"SchemeName\":\"IBAN\","
                + "\"Identification\":\"" + escape(normalizedIban) + "\","
                + "\"Name\":\"" + escape(req.creditorName() == null ? req.tradingName() : req.creditorName()) + "\""
                + "},"
                + "\"UserName\":\"" + escape(req.userName()) + "\","
                + "\"TradingName\":\"" + escape(req.tradingName()) + "\""
                + "},"
                + "\"Risk\":{\"PaymentContextCode\":\"" + escape(req.paymentContextCode() == null ? "EcommerceGoods" : req.paymentContextCode()) + "\"}"
                + "}";
        String innerJwt = signPs256("JWT", req.signingKid(), payload, tppSigningKey);
        return encryptNestedJwe(innerJwt, req.lfiEncryptionKid(), lfiEncryptionKey);
    }

    public static VerifiedPiiPayload decryptAndVerifyEncryptedPii(
            String compactJwe,
            PrivateKey lfiDecryptionKey,
            PublicKey tppVerificationKey,
            String expectedIssuer,
            Instant now
    ) {
        String innerJwt = decryptNestedJwe(compactJwe, lfiDecryptionKey);
        String payload = verifyPs256AndExtractPayload(innerJwt, tppVerificationKey);
        if (payload == null) {
            throw new SecurityException("Inner PS256 JWS signature verification failed");
        }
        String aud = extractJsonString(payload, "aud");
        if (!Objects.equals(expectedIssuer, aud)) {
            throw new SecurityException("Encrypted PII aud does not match issuer");
        }
        long iat = extractJsonLong(payload, "iat");
        long nbf = extractJsonLong(payload, "nbf");
        long exp = extractJsonLong(payload, "exp");
        long nowSec = now.getEpochSecond();
        if (nbf > nowSec || exp <= nowSec) {
            throw new SecurityException("Encrypted PII JWT time claims outside valid window");
        }
        return new VerifiedPiiPayload(
                extractJsonString(payload, "iss"),
                aud,
                extractJsonString(payload, "Identification"),
                extractJsonString(payload, "UserName"),
                extractJsonString(payload, "TradingName"),
                iat,
                exp
        );
    }

    public static String prepareParRequestObjectJwt(
            ParRequestObjectRequest req,
            PrivateKey tppSigningKey,
            Instant now
    ) {
        Objects.requireNonNull(req, "req is required");
        Objects.requireNonNull(tppSigningKey, "tppSigningKey is required");
        Objects.requireNonNull(now, "now is required");
        requireNonBlank(req.clientId(), "clientId");
        requireHttps(req.issuer(), "issuer");
        requireNonBlank(req.signingKid(), "signingKid");
        requireHttps(req.redirectUri(), "redirectUri");
        requireNonBlank(req.scope(), "scope");
        requireNonBlank(req.consentId(), "consentId");
        requireNonBlank(req.encryptedPiiJwe(), "encryptedPiiJwe");
        requireNonBlank(req.pkceCodeChallenge(), "pkceCodeChallenge");
        requireTtl(req.ttlSeconds());

        long iat = now.getEpochSecond();
        long exp = iat + req.ttlSeconds();
        String payload = "{"
                + "\"iss\":\"" + escape(req.clientId()) + "\","
                + "\"aud\":\"" + escape(req.issuer()) + "\","
                + "\"client_id\":\"" + escape(req.clientId()) + "\","
                + "\"response_type\":\"" + escape(req.responseType()) + "\","
                + "\"response_mode\":\"jwt\","
                + "\"redirect_uri\":\"" + escape(req.redirectUri()) + "\","
                + "\"scope\":\"" + escape(req.scope()) + "\","
                + "\"state\":\"" + escape(req.state()) + "\","
                + "\"nonce\":\"" + escape(req.nonce()) + "\","
                + "\"code_challenge\":\"" + escape(req.pkceCodeChallenge()) + "\","
                + "\"code_challenge_method\":\"S256\","
                + "\"iat\":" + iat + ","
                + "\"nbf\":" + iat + ","
                + "\"exp\":" + exp + ","
                + "\"jti\":\"" + UUID.randomUUID() + "\","
                + "\"authorization_details\":[{\"type\":\"urn:openfinanceuae:service-initiation-consent:v1.2\","
                + "\"consent\":{\"ConsentId\":\"" + escape(req.consentId()) + "\","
                + "\"PersonalIdentifiableInformation\":\"" + escape(req.encryptedPiiJwe()) + "\","
                + "\"UserName\":\"" + escape(req.userName()) + "\","
                + "\"TradingName\":\"" + escape(req.tradingName()) + "\"}}]"
                + "}";
        return signPs256("oauth-authz-req+jwt", req.signingKid(), payload, tppSigningKey);
    }

    public static boolean verifyParRequestObjectJwt(
            String compactJwt,
            PublicKey tppVerificationKey,
            String expectedIssuer,
            String expectedClientId,
            Instant now
    ) {
        String payload = verifyPs256AndExtractPayload(compactJwt, tppVerificationKey);
        if (payload == null) {
            return false;
        }
        long nowSec = now.getEpochSecond();
        long iat = extractJsonLong(payload, "iat");
        long nbf = extractJsonLong(payload, "nbf");
        long exp = extractJsonLong(payload, "exp");
        return Objects.equals(expectedIssuer, extractJsonString(payload, "aud"))
                && Objects.equals(expectedClientId, extractJsonString(payload, "iss"))
                && Objects.equals(expectedClientId, extractJsonString(payload, "client_id"))
                && "S256".equals(extractJsonString(payload, "code_challenge_method"))
                && nbf <= nowSec && iat <= nowSec && exp > nowSec && (exp - iat) <= 300;
    }

    public static String prepareClientAssertionJwt(
            ClientAssertionRequest req,
            PrivateKey tppSigningKey,
            Instant now
    ) {
        Objects.requireNonNull(req, "req is required");
        Objects.requireNonNull(tppSigningKey, "tppSigningKey is required");
        Objects.requireNonNull(now, "now is required");
        requireNonBlank(req.clientId(), "clientId");
        requireHttps(req.issuer(), "issuer");
        requireNonBlank(req.signingKid(), "signingKid");
        requireTtl(req.ttlSeconds());

        long iat = now.getEpochSecond();
        long exp = iat + req.ttlSeconds();
        String payload = "{"
                + "\"iss\":\"" + escape(req.clientId()) + "\","
                + "\"sub\":\"" + escape(req.clientId()) + "\","
                + "\"aud\":\"" + escape(req.issuer()) + "\","
                + "\"iat\":" + iat + ","
                + "\"nbf\":" + iat + ","
                + "\"exp\":" + exp + ","
                + "\"jti\":\"" + UUID.randomUUID() + "\""
                + "}";
        return signPs256("JWT", req.signingKid(), payload, tppSigningKey);
    }

    public static boolean verifyClientAssertionJwt(
            String compactJwt,
            PublicKey tppVerificationKey,
            String expectedIssuer,
            String expectedClientId,
            Instant now
    ) {
        String payload = verifyPs256AndExtractPayload(compactJwt, tppVerificationKey);
        if (payload == null) {
            return false;
        }
        long nowSec = now.getEpochSecond();
        long iat = extractJsonLong(payload, "iat");
        long nbf = extractJsonLong(payload, "nbf");
        long exp = extractJsonLong(payload, "exp");
        return Objects.equals(expectedIssuer, extractJsonString(payload, "aud"))
                && Objects.equals(expectedClientId, extractJsonString(payload, "iss"))
                && Objects.equals(expectedClientId, extractJsonString(payload, "sub"))
                && nbf <= nowSec && iat <= nowSec && exp > nowSec && (exp - iat) <= 300;
    }

    private static String signPs256(String typ, String kid, String payloadJson, PrivateKey privateKey) {
        String headerJson = "{\"alg\":\"PS256\",\"typ\":\"" + escape(typ) + "\",\"kid\":\"" + escape(kid) + "\"}";
        String signingInput = B64U.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "." + B64U.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        try {
            Signature sig = Signature.getInstance("RSASSA-PSS");
            sig.setParameter(PS256_SPEC);
            sig.initSign(privateKey);
            sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + B64U.encodeToString(sig.sign());
        } catch (Exception ex) {
            throw new IllegalStateException("PS256 signing failed", ex);
        }
    }

    private static String verifyPs256AndExtractPayload(String compactJwt, PublicKey publicKey) {
        if (compactJwt == null || compactJwt.isBlank()) {
            return null;
        }
        String[] parts = compactJwt.split("\\.");
        if (parts.length != 3) {
            return null;
        }
        try {
            String header = new String(B64U_DEC.decode(parts[0]), StandardCharsets.UTF_8);
            if (!"PS256".equals(extractJsonString(header, "alg"))) {
                return null;
            }
            Signature sig = Signature.getInstance("RSASSA-PSS");
            sig.setParameter(PS256_SPEC);
            sig.initVerify(publicKey);
            sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!sig.verify(B64U_DEC.decode(parts[2]))) {
                return null;
            }
            return new String(B64U_DEC.decode(parts[1]), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String encryptNestedJwe(String innerJwt, String lfiKid, PublicKey lfiPublicKey) {
        try {
            String headerJson = "{\"alg\":\"RSA-OAEP-256\",\"enc\":\"A256GCM\",\"cty\":\"JWT\",\"kid\":\"" + escape(lfiKid) + "\"}";
            String encodedHeader = B64U.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));

            byte[] cekBytes = new byte[32];
            RNG.nextBytes(cekBytes);
            SecretKey cek = new SecretKeySpec(cekBytes, "AES");

            Cipher keyWrap = Cipher.getInstance("RSA/ECB/OAEPPadding");
            keyWrap.init(Cipher.ENCRYPT_MODE, lfiPublicKey, RSA_OAEP_256_SPEC);
            byte[] encryptedKey = keyWrap.doFinal(cekBytes);

            byte[] iv = new byte[GCM_IV_BYTES];
            RNG.nextBytes(iv);
            Cipher aesGcm = Cipher.getInstance("AES/GCM/NoPadding");
            aesGcm.init(Cipher.ENCRYPT_MODE, cek, new GCMParameterSpec(GCM_TAG_BITS, iv));
            aesGcm.updateAAD(encodedHeader.getBytes(StandardCharsets.US_ASCII));
            byte[] ctWithTag = aesGcm.doFinal(innerJwt.getBytes(StandardCharsets.UTF_8));
            int ctLen = ctWithTag.length - 16;
            byte[] ct = new byte[ctLen];
            byte[] tag = new byte[16];
            System.arraycopy(ctWithTag, 0, ct, 0, ctLen);
            System.arraycopy(ctWithTag, ctLen, tag, 0, 16);

            return encodedHeader + "."
                    + B64U.encodeToString(encryptedKey) + "."
                    + B64U.encodeToString(iv) + "."
                    + B64U.encodeToString(ct) + "."
                    + B64U.encodeToString(tag);
        } catch (Exception ex) {
            throw new IllegalStateException("JWE encryption failed", ex);
        }
    }

    private static String decryptNestedJwe(String compactJwe, PrivateKey lfiPrivateKey) {
        if (compactJwe == null || compactJwe.isBlank()) {
            throw new SecurityException("Missing compact JWE");
        }
        String[] parts = compactJwe.split("\\.", -1);
        if (parts.length != 5) {
            throw new SecurityException("Malformed compact JWE");
        }
        try {
            String header = new String(B64U_DEC.decode(parts[0]), StandardCharsets.UTF_8);
            if (!"RSA-OAEP-256".equals(extractJsonString(header, "alg"))
                    || !"A256GCM".equals(extractJsonString(header, "enc"))) {
                throw new SecurityException("Unsupported JWE algorithm");
            }
            Cipher keyUnwrap = Cipher.getInstance("RSA/ECB/OAEPPadding");
            keyUnwrap.init(Cipher.DECRYPT_MODE, lfiPrivateKey, RSA_OAEP_256_SPEC);
            byte[] cekBytes = keyUnwrap.doFinal(B64U_DEC.decode(parts[1]));
            SecretKey cek = new SecretKeySpec(cekBytes, "AES");

            byte[] iv = B64U_DEC.decode(parts[2]);
            byte[] ct = B64U_DEC.decode(parts[3]);
            byte[] tag = B64U_DEC.decode(parts[4]);
            byte[] ctWithTag = new byte[ct.length + tag.length];
            System.arraycopy(ct, 0, ctWithTag, 0, ct.length);
            System.arraycopy(tag, 0, ctWithTag, ct.length, tag.length);

            Cipher aesGcm = Cipher.getInstance("AES/GCM/NoPadding");
            aesGcm.init(Cipher.DECRYPT_MODE, cek, new GCMParameterSpec(GCM_TAG_BITS, iv));
            aesGcm.updateAAD(parts[0].getBytes(StandardCharsets.US_ASCII));
            return new String(aesGcm.doFinal(ctWithTag), StandardCharsets.UTF_8);
        } catch (SecurityException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new SecurityException("JWE decryption failed", ex);
        }
    }

    private static String extractJsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"").matcher(json);
        return m.find() ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : "";
    }

    private static long extractJsonLong(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        return m.find() ? Long.parseLong(m.group(1)) : -1L;
    }

    private static void requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private static void requireHttps(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must be HTTPS");
        }
        URI uri = URI.create(value.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException(field + " must be a valid HTTPS URI");
        }
    }

    private static void requireTtl(int ttlSeconds) {
        if (ttlSeconds < 30 || ttlSeconds > 300) {
            throw new IllegalArgumentException("ttlSeconds must be between 30 and 300");
        }
    }

    private static String escape(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
