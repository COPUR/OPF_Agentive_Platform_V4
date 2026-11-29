package com.xbank.opf.party.infrastructure.config.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.Ed25519Verifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * Validates RFC 9449 OAuth 2.0 Demonstrating Proof-of-Possession (DPoP) JWT proofs
 * for CBUAE Open Finance / FAPI 2.0 API boundaries.
 */
@Component
public class DpopProofValidator {

    public static final String DPOP_MEDIA_TYPE = "dpop+jwt";
    public static final Duration DEFAULT_MAX_PROOF_AGE = Duration.ofSeconds(60);
    public static final Duration DEFAULT_ALLOWED_FUTURE_SKEW = Duration.ofSeconds(5);

    private final Clock clock;
    private final Duration maxProofAge;
    private final Duration allowedFutureSkew;
    private final ConcurrentMap<String, Instant> seenJtiExpirations = new ConcurrentHashMap<>();

    public DpopProofValidator() {
        this(Clock.systemUTC(), DEFAULT_MAX_PROOF_AGE, DEFAULT_ALLOWED_FUTURE_SKEW);
    }

    public DpopProofValidator(Clock clock, Duration maxProofAge, Duration allowedFutureSkew) {
        this.clock = Objects.requireNonNull(clock, "Clock is required");
        this.maxProofAge = Objects.requireNonNull(maxProofAge, "maxProofAge is required");
        this.allowedFutureSkew = Objects.requireNonNull(allowedFutureSkew, "allowedFutureSkew is required");
        if (maxProofAge.isZero() || maxProofAge.isNegative()) {
            throw new IllegalArgumentException("maxProofAge must be positive");
        }
        if (allowedFutureSkew.isNegative()) {
            throw new IllegalArgumentException("allowedFutureSkew cannot be negative");
        }
    }

    public DpopValidationResult validate(
            String dpopProofHeader,
            String expectedHttpMethod,
            String expectedHttpUri,
            String accessToken
    ) {
        return validate(dpopProofHeader, expectedHttpMethod, expectedHttpUri, accessToken, null);
    }

    public DpopValidationResult validate(
            String dpopProofHeader,
            String expectedHttpMethod,
            String expectedHttpUri,
            String accessToken,
            String expectedJkt
    ) {
        if (dpopProofHeader == null || dpopProofHeader.isBlank()) {
            throw new DpopValidationException("DPOP_MISSING", "DPoP proof header is required");
        }
        if (expectedHttpMethod == null || expectedHttpMethod.isBlank()) {
            throw new DpopValidationException("DPOP_INVALID_REQUEST", "Expected HTTP method is required");
        }
        if (expectedHttpUri == null || expectedHttpUri.isBlank()) {
            throw new DpopValidationException("DPOP_INVALID_REQUEST", "Expected HTTP URI is required");
        }

        SignedJWT signedJwt = parseSignedJwt(dpopProofHeader.trim());
        JWSHeader header = signedJwt.getHeader();
        validateHeaderType(header);
        JWSAlgorithm algorithm = validateAsymmetricAlgorithm(header);
        JWK jwk = validateEmbeddedPublicJwk(header);
        verifySignature(signedJwt, algorithm, jwk);

        JWTClaimsSet claims = extractClaims(signedJwt);
        String jti = requireClaimText(claims, "jti", "DPOP_MISSING_JTI");
        String htm = requireClaimText(claims, "htm", "DPOP_MISSING_HTM");
        String htu = requireClaimText(claims, "htu", "DPOP_MISSING_HTU");

        if (!htm.equalsIgnoreCase(expectedHttpMethod.trim())) {
            throw new DpopValidationException(
                    "DPOP_HTM_MISMATCH",
                    "DPoP htm claim does not match HTTP method " + expectedHttpMethod
            );
        }

        String normalizedHtu = normalizeHtu(htu);
        String normalizedExpectedUri = normalizeHtu(expectedHttpUri);
        if (!normalizedHtu.equals(normalizedExpectedUri)) {
            throw new DpopValidationException(
                    "DPOP_HTU_MISMATCH",
                    "DPoP htu claim does not match target HTTP URI"
            );
        }

        Instant now = Instant.now(clock);
        Instant issuedAt = validateFreshness(claims, now);
        validateAccessTokenHash(claims, accessToken);

        String jkt = computeThumbprint(jwk);
        if (expectedJkt != null && !expectedJkt.isBlank() && !constantTimeEquals(jkt, expectedJkt.trim())) {
            throw new DpopValidationException(
                    "DPOP_JKT_MISMATCH",
                    "DPoP public key thumbprint does not match bound access token cnf.jkt"
            );
        }

        enforceReplayCache(jti, now);
        return new DpopValidationResult(jkt, jti, htm.toUpperCase(Locale.ROOT), normalizedHtu, issuedAt);
    }

    public static String computeAccessTokenHash(String accessToken) {
        String rawToken = stripAuthScheme(accessToken);
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Access token is required to compute ath");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", exception);
        }
    }

    private SignedJWT parseSignedJwt(String compactJwt) {
        try {
            return SignedJWT.parse(compactJwt);
        } catch (ParseException exception) {
            throw new DpopValidationException("DPOP_MALFORMED", "Malformed DPoP JWT proof", exception);
        }
    }

    private void validateHeaderType(JWSHeader header) {
        if (header.getType() == null || !DPOP_MEDIA_TYPE.equalsIgnoreCase(header.getType().getType())) {
            throw new DpopValidationException("DPOP_INVALID_TYP", "DPoP JWT header typ must be dpop+jwt");
        }
    }

    private JWSAlgorithm validateAsymmetricAlgorithm(JWSHeader header) {
        JWSAlgorithm alg = header.getAlgorithm();
        if (alg == null || "none".equalsIgnoreCase(alg.getName())) {
            throw new DpopValidationException("DPOP_INVALID_ALG", "DPoP JWT algorithm cannot be missing or none");
        }
        boolean supportedAsymmetric = JWSAlgorithm.Family.RSA.contains(alg)
                || JWSAlgorithm.Family.EC.contains(alg)
                || JWSAlgorithm.EdDSA.equals(alg);
        if (!supportedAsymmetric) {
            throw new DpopValidationException(
                    "DPOP_UNSUPPORTED_ALG",
                    "DPoP JWT algorithm must be an asymmetric signature algorithm: " + alg.getName()
            );
        }
        return alg;
    }

    private JWK validateEmbeddedPublicJwk(JWSHeader header) {
        JWK jwk = header.getJWK();
        if (jwk == null) {
            throw new DpopValidationException("DPOP_MISSING_JWK", "DPoP JWT header must contain an embedded public jwk");
        }
        if (jwk.isPrivate()) {
            throw new DpopValidationException("DPOP_PRIVATE_JWK_FORBIDDEN", "DPoP embedded jwk must not contain private key parameters");
        }
        return jwk;
    }

    private void verifySignature(SignedJWT signedJwt, JWSAlgorithm alg, JWK jwk) {
        try {
            JWSVerifier verifier;
            if (JWSAlgorithm.Family.RSA.contains(alg) && jwk instanceof RSAKey rsaKey) {
                verifier = new RSASSAVerifier(rsaKey);
            } else if (JWSAlgorithm.Family.EC.contains(alg) && jwk instanceof ECKey ecKey) {
                verifier = new ECDSAVerifier(ecKey);
            } else if (JWSAlgorithm.EdDSA.equals(alg) && jwk instanceof OctetKeyPair okp) {
                verifier = new Ed25519Verifier(okp);
            } else {
                throw new DpopValidationException(
                        "DPOP_KEY_ALG_MISMATCH",
                        "DPoP embedded jwk type does not match algorithm " + alg.getName()
                );
            }
            if (!signedJwt.verify(verifier)) {
                throw new DpopValidationException("DPOP_INVALID_SIGNATURE", "DPoP JWT signature verification failed");
            }
        } catch (JOSEException exception) {
            throw new DpopValidationException("DPOP_SIGNATURE_ERROR", "Unable to verify DPoP JWT signature", exception);
        }
    }

    private JWTClaimsSet extractClaims(SignedJWT signedJwt) {
        try {
            JWTClaimsSet claims = signedJwt.getJWTClaimsSet();
            if (claims == null) {
                throw new DpopValidationException("DPOP_MALFORMED", "DPoP JWT payload claims are missing");
            }
            return claims;
        } catch (ParseException exception) {
            throw new DpopValidationException("DPOP_MALFORMED", "Unable to parse DPoP JWT claims", exception);
        }
    }

    private String requireClaimText(JWTClaimsSet claims, String claimName, String errorCode) {
        Object value = claims.getClaim(claimName);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new DpopValidationException(errorCode, "DPoP claim '" + claimName + "' is required");
        }
        return text.trim();
    }

    private Instant validateFreshness(JWTClaimsSet claims, Instant now) {
        Date iatDate = claims.getIssueTime();
        if (iatDate == null) {
            throw new DpopValidationException("DPOP_MISSING_IAT", "DPoP claim 'iat' is required");
        }
        Instant issuedAt = iatDate.toInstant();
        if (issuedAt.isBefore(now.minus(maxProofAge))) {
            throw new DpopValidationException("DPOP_EXPIRED", "DPoP proof iat is outside freshness window");
        }
        if (issuedAt.isAfter(now.plus(allowedFutureSkew))) {
            throw new DpopValidationException("DPOP_FUTURE_IAT", "DPoP proof iat is too far in the future");
        }
        return issuedAt;
    }

    private void validateAccessTokenHash(JWTClaimsSet claims, String accessToken) {
        String rawToken = stripAuthScheme(accessToken);
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        String ath = requireClaimText(claims, "ath", "DPOP_MISSING_ATH");
        String expectedAth = computeAccessTokenHash(rawToken);
        if (!constantTimeEquals(ath, expectedAth)) {
            throw new DpopValidationException(
                    "DPOP_ATH_MISMATCH",
                    "DPoP ath claim does not match SHA-256 hash of presented access token"
            );
        }
    }

    private String computeThumbprint(JWK jwk) {
        try {
            return jwk.computeThumbprint().toString();
        } catch (JOSEException exception) {
            throw new DpopValidationException("DPOP_THUMBPRINT_ERROR", "Unable to compute JWK thumbprint", exception);
        }
    }

    private void enforceReplayCache(String jti, Instant now) {
        seenJtiExpirations.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        Instant retentionExpiry = now.plus(maxProofAge).plus(allowedFutureSkew);
        Instant existing = seenJtiExpirations.putIfAbsent(jti, retentionExpiry);
        if (existing != null) {
            throw new DpopValidationException("DPOP_REPLAY_DETECTED", "DPoP proof jti replay detected: " + jti);
        }
    }

    private String normalizeHtu(String rawUri) {
        try {
            URI parsed = URI.create(rawUri.trim());
            if (parsed.getScheme() == null || parsed.getRawAuthority() == null) {
                throw new DpopValidationException("DPOP_INVALID_HTU", "DPoP htu must be an absolute HTTP/HTTPS URI");
            }
            String scheme = parsed.getScheme().toLowerCase(Locale.ROOT);
            if (!"https".equals(scheme) && !"http".equals(scheme)) {
                throw new DpopValidationException("DPOP_INVALID_HTU", "DPoP htu scheme must be http or https");
            }
            String authority = parsed.getRawAuthority().toLowerCase(Locale.ROOT);
            String path = parsed.getRawPath();
            if (path == null || path.isEmpty()) {
                path = "/";
            }
            return scheme + "://" + authority + path;
        } catch (IllegalArgumentException exception) {
            throw new DpopValidationException("DPOP_INVALID_HTU", "Invalid DPoP htu URI: " + rawUri, exception);
        }
    }

    private static String stripAuthScheme(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.regionMatches(true, 0, "DPoP ", 0, 5)) {
            return trimmed.substring(5).trim();
        }
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        return trimmed;
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }

    public record DpopValidationResult(
            String jkt,
            String jti,
            String htm,
            String htu,
            Instant issuedAt
    ) {
    }

    public static class DpopValidationException extends RuntimeException {
        private final String errorCode;

        public DpopValidationException(String errorCode, String message) {
            super(message);
            this.errorCode = errorCode;
        }

        public DpopValidationException(String errorCode, String message, Throwable cause) {
            super(message, cause);
            this.errorCode = errorCode;
        }

        public String getErrorCode() {
            return errorCode;
        }
    }
}
