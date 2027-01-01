package com.xbank.opf.party.infrastructure.adapter.out.security;

import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationCommand;
import com.xbank.opf.party.domain.model.TppSandboxO3Policy;
import com.xbank.opf.party.domain.port.out.TppLocalO3CryptoPort;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Pure Java 25 JCA local cryptographic adapter implementing Nebras TPP local O3 pre-request functions
 * (PS256 RSASSA-PSS signing, RSA-OAEP-256 + A256GCM nested JWE PII encryption, PKCE S256) with zero network I/O.
 */
@Component
public class JcaTppLocalO3CryptoAdapter implements TppLocalO3CryptoPort {

    private static final Base64.Encoder B64U = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64U_DEC = Base64.getUrlDecoder();
    private static final SecureRandom RNG = new SecureRandom();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final PSSParameterSpec PS256_SPEC =
            new PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1);
    private static final OAEPParameterSpec RSA_OAEP_256_SPEC =
            new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);

    private final KeyPair tppSigningKeyPair;
    private final KeyPair lfiEncryptionKeyPair;

    public JcaTppLocalO3CryptoAdapter() {
        this(generateRsa2048KeyPair(), generateRsa2048KeyPair());
    }

    public JcaTppLocalO3CryptoAdapter(KeyPair tppSigningKeyPair, KeyPair lfiEncryptionKeyPair) {
        this.tppSigningKeyPair = tppSigningKeyPair;
        this.lfiEncryptionKeyPair = lfiEncryptionKeyPair;
    }

    public static KeyPair generateRsa2048KeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("RSA-2048 key generation failed", ex);
        }
    }

    @Override
    public PreparedCryptoBundle prepareAllLocalArtifacts(TppLocalO3PrepareCommand command, Instant now) {
        long iat = now.getEpochSecond();
        long nbf = iat;
        long exp = iat + command.ttlSeconds();
        String pkceChallenge = computePkceS256(command.pkceCodeVerifier());

        // Step 1: Prepare Encrypted PII (nested PS256 JWS wrapped in RSA-OAEP-256 + A256GCM JWE)
        Map<String, Object> piiClaims = new LinkedHashMap<>();
        piiClaims.put("iss", command.clientId());
        piiClaims.put("aud", command.issuer());
        piiClaims.put("iat", iat);
        piiClaims.put("nbf", nbf);
        piiClaims.put("exp", exp);
        piiClaims.put("jti", UUID.randomUUID().toString());
        piiClaims.put("Initiation", Map.of(
                "CreditorAccount", Map.of(
                        "SchemeName", "IBAN",
                        "Identification", command.creditorIban(),
                        "Name", command.creditorName()
                ),
                "UserName", command.userName(),
                "TradingName", command.tradingName()
        ));
        piiClaims.put("Risk", Map.of("PaymentContextCode", command.paymentContextCode()));

        String innerPiiJwt = signPs256Jwt("JWT", command.signingKid(), piiClaims, tppSigningKeyPair.getPrivate());
        String encryptedPiiJwe = encryptNestedJwe(innerPiiJwt, command.lfiEncryptionKid(), lfiEncryptionKeyPair.getPublic());

        // Step 2: Prepare Request Object JWT for PAR end-point
        Map<String, Object> parClaims = new LinkedHashMap<>();
        parClaims.put("iss", command.clientId());
        parClaims.put("aud", command.issuer());
        parClaims.put("client_id", command.clientId());
        parClaims.put("response_type", command.responseType());
        parClaims.put("response_mode", "jwt");
        parClaims.put("redirect_uri", command.redirectUri());
        parClaims.put("scope", command.scope());
        parClaims.put("state", command.state());
        parClaims.put("nonce", command.nonce());
        parClaims.put("code_challenge", pkceChallenge);
        parClaims.put("code_challenge_method", "S256");
        parClaims.put("iat", iat);
        parClaims.put("nbf", nbf);
        parClaims.put("exp", exp);
        parClaims.put("jti", UUID.randomUUID().toString());
        parClaims.put("authorization_details", List.of(Map.of(
                "type", "urn:openfinanceuae:service-initiation-consent:v1.2",
                "specRelease", command.specRelease(),
                "consent", Map.of(
                        "ConsentId", command.consentId(),
                        "PersonalIdentifiableInformation", encryptedPiiJwe,
                        "CreditorAccount", Map.of(
                                "SchemeName", "IBAN",
                                "Identification", command.creditorIban()
                        ),
                        "UserName", command.userName(),
                        "TradingName", command.tradingName()
                )
        )));
        String parRequestObjectJwt = signPs256Jwt("oauth-authz-req+jwt", command.signingKid(), parClaims, tppSigningKeyPair.getPrivate());

        // Step 3: Prepare Client Assertion (private_key_jwt)
        Map<String, Object> assertionClaims = new LinkedHashMap<>();
        assertionClaims.put("iss", command.clientId());
        assertionClaims.put("sub", command.clientId());
        assertionClaims.put("aud", command.issuer());
        assertionClaims.put("iat", iat);
        assertionClaims.put("nbf", nbf);
        assertionClaims.put("exp", exp);
        assertionClaims.put("jti", UUID.randomUUID().toString());
        String clientAssertionJwt = signPs256Jwt("JWT", command.signingKid(), assertionClaims, tppSigningKeyPair.getPrivate());

        return new PreparedCryptoBundle(pkceChallenge, encryptedPiiJwe, parRequestObjectJwt, clientAssertionJwt);
    }

    @Override
    public CryptoVerificationOutcome verifyAllLocalArtifacts(TppLocalO3VerificationCommand command, Instant now) {
        String expectedIssuer = command.expectedIssuer() == null ? "" : command.expectedIssuer().trim();
        String expectedClientId = command.expectedClientId() == null ? "" : command.expectedClientId().trim();
        String expectedIban = TppSandboxO3Policy.normalizeIban(command.expectedCreditorIban());
        String expectedUserName = command.expectedUserName() == null ? "" : command.expectedUserName().trim();
        String expectedTradingName = command.expectedTradingName() == null ? "" : command.expectedTradingName().trim();

        boolean piiCryptoOk = false;
        boolean piiAudOk = false;
        boolean piiTimeOk = false;
        boolean ibanOk = false;
        boolean namesOk = false;

        try {
            String innerPiiJwt = decryptNestedJwe(command.encryptedPiiJwe(), lfiEncryptionKeyPair.getPrivate());
            JsonNode piiClaims = verifyPs256Jwt(innerPiiJwt, tppSigningKeyPair.getPublic());
            if (piiClaims != null) {
                piiCryptoOk = true;
                piiAudOk = expectedIssuer.equals(piiClaims.path("aud").asText());
                piiTimeOk = isTimeWindowValid(piiClaims, now);
                String actualIban = TppSandboxO3Policy.normalizeIban(
                        piiClaims.path("Initiation").path("CreditorAccount").path("Identification").asText());
                ibanOk = TppSandboxO3Policy.isValidUaeIban(actualIban)
                        && (expectedIban.isEmpty() || expectedIban.equals(actualIban));
                String actualUser = piiClaims.path("Initiation").path("UserName").asText("");
                String actualTrading = piiClaims.path("Initiation").path("TradingName").asText("");
                namesOk = !actualUser.isBlank() && !actualTrading.isBlank()
                        && (expectedUserName.isEmpty() || expectedUserName.equals(actualUser))
                        && (expectedTradingName.isEmpty() || expectedTradingName.equals(actualTrading));
            }
        } catch (RuntimeException ignored) {
            piiCryptoOk = false;
        }

        boolean parOk = false;
        boolean parAudOk = false;
        boolean parTimeOk = false;
        JsonNode parClaims = verifyPs256Jwt(command.parRequestObjectJwt(), tppSigningKeyPair.getPublic());
        if (parClaims != null) {
            parAudOk = expectedIssuer.equals(parClaims.path("aud").asText());
            parTimeOk = isTimeWindowValid(parClaims, now);
            String embeddedPii = parClaims.path("authorization_details").path(0)
                    .path("consent").path("PersonalIdentifiableInformation").asText("");
            parOk = expectedClientId.equals(parClaims.path("iss").asText())
                    && expectedClientId.equals(parClaims.path("client_id").asText())
                    && "S256".equals(parClaims.path("code_challenge_method").asText())
                    && !parClaims.path("jti").asText("").isBlank()
                    && embeddedPii.equals(command.encryptedPiiJwe());
        }

        boolean assertionOk = false;
        boolean assertionAudOk = false;
        boolean assertionTimeOk = false;
        JsonNode assertionClaims = verifyPs256Jwt(command.clientAssertionJwt(), tppSigningKeyPair.getPublic());
        if (assertionClaims != null) {
            assertionAudOk = expectedIssuer.equals(assertionClaims.path("aud").asText());
            assertionTimeOk = isTimeWindowValid(assertionClaims, now);
            assertionOk = expectedClientId.equals(assertionClaims.path("iss").asText())
                    && expectedClientId.equals(assertionClaims.path("sub").asText())
                    && !assertionClaims.path("jti").asText("").isBlank();
        }

        boolean audMatchesIssuer = piiAudOk && parAudOk && assertionAudOk;
        boolean timeClaimsValid = piiTimeOk && parTimeOk && assertionTimeOk;
        String failureReason = null;
        if (!piiCryptoOk) {
            failureReason = "ENCRYPTED_PII_DECRYPTION_OR_SIGNATURE_INVALID";
        } else if (!parOk) {
            failureReason = "PAR_REQUEST_OBJECT_SIGNATURE_OR_BINDING_INVALID";
        } else if (!assertionOk) {
            failureReason = "CLIENT_ASSERTION_PRIVATE_KEY_JWT_INVALID";
        } else if (!audMatchesIssuer) {
            failureReason = "AUDIENCE_DOES_NOT_MATCH_ISSUER";
        } else if (!timeClaimsValid) {
            failureReason = "JWT_TIME_CLAIMS_EXPIRED_OR_INVALID";
        } else if (!ibanOk) {
            failureReason = "CREDITOR_IBAN_MISMATCH_OR_INVALID";
        } else if (!namesOk) {
            failureReason = "PII_USERNAME_OR_TRADING_NAME_MISMATCH";
        }

        return new CryptoVerificationOutcome(
                piiCryptoOk,
                parOk,
                assertionOk,
                audMatchesIssuer,
                timeClaimsValid,
                ibanOk,
                namesOk,
                failureReason
        );
    }

    private static String computePkceS256(String codeVerifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return B64U.encodeToString(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String signPs256Jwt(
            String typ,
            String kid,
            Map<String, Object> claims,
            PrivateKey privateKey
    ) {
        try {
            Map<String, Object> header = new LinkedHashMap<>();
            header.put("alg", "PS256");
            header.put("typ", typ);
            header.put("kid", kid);
            String encodedHeader = B64U.encodeToString(JSON.writeValueAsBytes(header));
            String encodedPayload = B64U.encodeToString(JSON.writeValueAsBytes(claims));
            String signingInput = encodedHeader + "." + encodedPayload;

            Signature sig = Signature.getInstance("RSASSA-PSS");
            sig.setParameter(PS256_SPEC);
            sig.initSign(privateKey);
            sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + B64U.encodeToString(sig.sign());
        } catch (Exception ex) {
            throw new IllegalStateException("PS256 JWT signing failed", ex);
        }
    }

    private static JsonNode verifyPs256Jwt(String compactJwt, PublicKey publicKey) {
        if (compactJwt == null || compactJwt.isBlank()) {
            return null;
        }
        String[] parts = compactJwt.split("\\.");
        if (parts.length != 3) {
            return null;
        }
        try {
            JsonNode header = JSON.readTree(B64U_DEC.decode(parts[0]));
            if (!"PS256".equals(header.path("alg").asText())) {
                return null;
            }
            Signature sig = Signature.getInstance("RSASSA-PSS");
            sig.setParameter(PS256_SPEC);
            sig.initVerify(publicKey);
            sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!sig.verify(B64U_DEC.decode(parts[2]))) {
                return null;
            }
            return JSON.readTree(B64U_DEC.decode(parts[1]));
        } catch (Exception ex) {
            return null;
        }
    }

    private static String encryptNestedJwe(String innerJwt, String lfiKid, PublicKey lfiPublicKey) {
        try {
            Map<String, Object> header = new LinkedHashMap<>();
            header.put("alg", "RSA-OAEP-256");
            header.put("enc", "A256GCM");
            header.put("cty", "JWT");
            header.put("kid", lfiKid);
            String encodedHeader = B64U.encodeToString(JSON.writeValueAsBytes(header));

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
            throw new IllegalStateException("Nested JWE encryption failed", ex);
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
            JsonNode header = JSON.readTree(B64U_DEC.decode(parts[0]));
            if (!"RSA-OAEP-256".equals(header.path("alg").asText())
                    || !"A256GCM".equals(header.path("enc").asText())) {
                throw new SecurityException("Unsupported JWE header algorithms");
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
            throw new SecurityException("Nested JWE decryption failed", ex);
        }
    }

    private static boolean isTimeWindowValid(JsonNode claims, Instant now) {
        if (!claims.has("iat") || !claims.has("nbf") || !claims.has("exp")) {
            return false;
        }
        long nowSec = now.getEpochSecond();
        long iat = claims.path("iat").asLong();
        long nbf = claims.path("nbf").asLong();
        long exp = claims.path("exp").asLong();
        return nbf <= nowSec && iat <= nowSec && exp > nowSec && (exp - iat) <= 300;
    }
}
