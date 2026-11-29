package com.xbank.opf.party.infrastructure.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.xbank.opf.party.infrastructure.config.security.DpopProofValidator.DpopValidationException;
import com.xbank.opf.party.infrastructure.config.security.DpopProofValidator.DpopValidationResult;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DpopProofValidatorTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T10:00:00Z");
    private static final String TARGET_URI = "https://api.xbank.ae/open-banking/v3.1/aisp/accounts";
    private static RSAKey rsaKey;
    private static ECKey ecKey;

    private MutableClock clock;
    private DpopProofValidator validator;

    @BeforeAll
    static void generateKeys() throws Exception {
        rsaKey = new RSAKeyGenerator(2048).keyID("dpop-rsa-1").generate();
        ecKey = new ECKeyGenerator(Curve.P_256).keyID("dpop-ec-1").generate();
    }

    @BeforeEach
    void setUp() {
        clock = new MutableClock(FIXED_NOW);
        validator = new DpopProofValidator(clock, Duration.ofSeconds(60), Duration.ofSeconds(5));
    }

    @Test
    void validatesValidRsaDpopProofWithAccessTokenHashAndJktBinding() throws Exception {
        String accessToken = "eyJhbGciOiJSUzI1NiJ9.access-payload.sig";
        String ath = DpopProofValidator.computeAccessTokenHash(accessToken);
        String proof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-rsa-1",
                "GET",
                TARGET_URI,
                FIXED_NOW.minusSeconds(5),
                ath
        );

        DpopValidationResult result = validator.validate(
                proof,
                "GET",
                TARGET_URI + "?page=2#section",
                "DPoP " + accessToken,
                rsaKey.computeThumbprint().toString()
        );

        assertThat(result.jti()).isEqualTo("jti-rsa-1");
        assertThat(result.htm()).isEqualTo("GET");
        assertThat(result.htu()).isEqualTo(TARGET_URI);
        assertThat(result.jkt()).isEqualTo(rsaKey.computeThumbprint().toString());
        assertThat(result.issuedAt()).isEqualTo(FIXED_NOW.minusSeconds(5));
    }

    @Test
    void validatesValidEcDpopProofWithoutAccessToken() throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("dpop+jwt"))
                .jwk(ecKey.toPublicJWK())
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .jwtID("jti-ec-1")
                .claim("htm", "POST")
                .claim("htu", TARGET_URI)
                .issueTime(Date.from(FIXED_NOW))
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        jwt.sign(new ECDSASigner(ecKey));

        DpopValidationResult result = validator.validate(jwt.serialize(), "post", TARGET_URI, null);

        assertThat(result.jti()).isEqualTo("jti-ec-1");
        assertThat(result.htm()).isEqualTo("POST");
        assertThat(result.jkt()).isEqualTo(ecKey.computeThumbprint().toString());
    }

    @Test
    void rejectsWrongHeaderTyp() throws Exception {
        String proof = signRsaProof(
                JOSEObjectType.JWT,
                rsaKey.toPublicJWK(),
                "jti-bad-typ",
                "GET",
                TARGET_URI,
                FIXED_NOW,
                null
        );

        assertThatThrownBy(() -> validator.validate(proof, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_INVALID_TYP");
    }

    @Test
    void rejectsNoneAndSymmetricAlgorithms() throws Exception {
        String unsignedHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"dpop+jwt\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"jti\":\"1\",\"htm\":\"GET\",\"htu\":\"https://api.xbank.ae/a\",\"iat\":1}".getBytes(StandardCharsets.UTF_8));
        String noneJwt = unsignedHeader + "." + payload + ".";

        assertThatThrownBy(() -> validator.validate(noneJwt, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isIn("DPOP_MALFORMED", "DPOP_INVALID_ALG");

        JWSHeader hsHeader = new JWSHeader.Builder(JWSAlgorithm.HS256)
                .type(new JOSEObjectType("dpop+jwt"))
                .jwk(rsaKey.toPublicJWK())
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .jwtID("jti-hs")
                .claim("htm", "GET")
                .claim("htu", TARGET_URI)
                .issueTime(Date.from(FIXED_NOW))
                .build();
        SignedJWT hsJwt = new SignedJWT(hsHeader, claims);
        hsJwt.sign(new MACSigner("0123456789abcdef0123456789abcdef"));

        assertThatThrownBy(() -> validator.validate(hsJwt.serialize(), "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_UNSUPPORTED_ALG");
    }

    @Test
    void rejectsMissingOrPrivateEmbeddedJwk() throws Exception {
        JWSHeader noJwkHeader = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(new JOSEObjectType("dpop+jwt"))
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .jwtID("jti-no-jwk")
                .claim("htm", "GET")
                .claim("htu", TARGET_URI)
                .issueTime(Date.from(FIXED_NOW))
                .build();
        SignedJWT noJwkJwt = new SignedJWT(noJwkHeader, claims);
        noJwkJwt.sign(new RSASSASigner(rsaKey));

        assertThatThrownBy(() -> validator.validate(noJwkJwt.serialize(), "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_MISSING_JWK");

        String rawHeaderJson = "{\"alg\":\"RS256\",\"typ\":\"dpop+jwt\",\"jwk\":" + rsaKey.toJSONString() + "}";
        String rawPayloadJson = "{\"jti\":\"jti-priv-jwk\",\"htm\":\"GET\",\"htu\":\"" + TARGET_URI + "\",\"iat\":"
                + FIXED_NOW.getEpochSecond() + "}";
        String privateJwkProof = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(rawHeaderJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(rawPayloadJson.getBytes(StandardCharsets.UTF_8))
                + ".fakesig";

        assertThatThrownBy(() -> validator.validate(privateJwkProof, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isIn("DPOP_MALFORMED", "DPOP_PRIVATE_JWK_FORBIDDEN");
    }

    @Test
    void rejectsInvalidSignatureWhenSignedWithDifferentKey() throws Exception {
        RSAKey otherRsaKey = new RSAKeyGenerator(2048).keyID("other").generate();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(new JOSEObjectType("dpop+jwt"))
                .jwk(rsaKey.toPublicJWK())
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .jwtID("jti-bad-sig")
                .claim("htm", "GET")
                .claim("htu", TARGET_URI)
                .issueTime(Date.from(FIXED_NOW))
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        jwt.sign(new RSASSASigner(otherRsaKey));

        assertThatThrownBy(() -> validator.validate(jwt.serialize(), "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_INVALID_SIGNATURE");
    }

    @Test
    void rejectsMismatchedHtmAndHtu() throws Exception {
        String proof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-htm",
                "POST",
                TARGET_URI,
                FIXED_NOW,
                null
        );

        assertThatThrownBy(() -> validator.validate(proof, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_HTM_MISMATCH");

        assertThatThrownBy(() -> validator.validate(proof, "POST", "https://api.xbank.ae/other", null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_HTU_MISMATCH");
    }

    @Test
    void rejectsExpiredAndFutureIssuedAtProofs() throws Exception {
        String expiredProof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-expired",
                "GET",
                TARGET_URI,
                FIXED_NOW.minusSeconds(61),
                null
        );
        assertThatThrownBy(() -> validator.validate(expiredProof, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_EXPIRED");

        String futureProof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-future",
                "GET",
                TARGET_URI,
                FIXED_NOW.plusSeconds(10),
                null
        );
        assertThatThrownBy(() -> validator.validate(futureProof, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_FUTURE_IAT");
    }

    @Test
    void rejectsReplayedJtiWithinWindowAndAllowsFreshProofAfterExpiry() throws Exception {
        String proof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-replay-1",
                "GET",
                TARGET_URI,
                FIXED_NOW,
                null
        );

        validator.validate(proof, "GET", TARGET_URI, null);

        assertThatThrownBy(() -> validator.validate(proof, "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_REPLAY_DETECTED");

        // Advance beyond retention window and verify cache eviction allows reuse with fresh iat
        clock.advance(Duration.ofSeconds(70));
        String freshProof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-replay-1",
                "GET",
                TARGET_URI,
                clock.instant(),
                null
        );
        assertThat(validator.validate(freshProof, "GET", TARGET_URI, null).jti()).isEqualTo("jti-replay-1");
    }

    @Test
    void rejectsMissingOrWrongAccessTokenHash() throws Exception {
        String proofWithoutAth = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-no-ath",
                "GET",
                TARGET_URI,
                FIXED_NOW,
                null
        );

        assertThatThrownBy(() -> validator.validate(proofWithoutAth, "GET", TARGET_URI, "Bearer access-123"))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_MISSING_ATH");

        String proofWrongAth = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-wrong-ath",
                "GET",
                TARGET_URI,
                FIXED_NOW,
                "wrong-ath-digest"
        );

        assertThatThrownBy(() -> validator.validate(proofWrongAth, "GET", TARGET_URI, "Bearer access-123"))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_ATH_MISMATCH");
    }

    @Test
    void rejectsBlankProofAndMismatchedJkt() throws Exception {
        assertThatThrownBy(() -> validator.validate("  ", "GET", TARGET_URI, null))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_MISSING");

        String proof = signRsaProof(
                new JOSEObjectType("dpop+jwt"),
                rsaKey.toPublicJWK(),
                "jti-jkt",
                "GET",
                TARGET_URI,
                FIXED_NOW,
                null
        );

        assertThatThrownBy(() -> validator.validate(proof, "GET", TARGET_URI, null, "wrong-thumbprint"))
                .isInstanceOf(DpopValidationException.class)
                .extracting("errorCode")
                .isEqualTo("DPOP_JKT_MISMATCH");
    }

    private static String signRsaProof(
            JOSEObjectType typ,
            RSAKey embeddedJwk,
            String jti,
            String htm,
            String htu,
            Instant iat,
            String ath
    ) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(typ)
                .jwk(embeddedJwk)
                .build();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .jwtID(jti)
                .claim("htm", htm)
                .claim("htu", htu)
                .issueTime(Date.from(iat));
        if (ath != null) {
            claims.claim("ath", ath);
        }
        SignedJWT jwt = new SignedJWT(header, claims.build());
        jwt.sign(new RSASSASigner(rsaKey));
        return jwt.serialize();
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
