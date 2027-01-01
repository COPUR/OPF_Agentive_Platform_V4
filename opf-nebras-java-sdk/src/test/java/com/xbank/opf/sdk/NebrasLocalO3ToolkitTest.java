package com.xbank.opf.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.sdk.security.NebrasLocalO3Toolkit;
import java.security.KeyPair;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class NebrasLocalO3ToolkitTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T03:10:00Z");
    private static final String ISSUER = "https://auth1.altareq1.sandbox.example.test";
    private static final String CLIENT_ID = "tpp-sdk-client-01";
    private static final String VALID_IBAN = "AE070331234567890123456";
    private static final String PKCE_VERIFIER = "nebras_sdk_local_o3_pkce_verifier_0123456789_abcdefg";

    @Test
    void executesAllThreeLocalO3CryptographicStepsAndVerifiesRoundTrip() {
        KeyPair tppSigningKeys = NebrasLocalO3Toolkit.generateRsa2048KeyPair();
        KeyPair lfiEncryptionKeys = NebrasLocalO3Toolkit.generateRsa2048KeyPair();

        // Step 1: Prepare Encrypted PII (nested PS256 JWS inside RSA-OAEP-256 + A256GCM JWE)
        String encryptedPii = NebrasLocalO3Toolkit.prepareEncryptedPii(
                new NebrasLocalO3Toolkit.PiiRequest(
                        CLIENT_ID,
                        ISSUER,
                        "tpp-sig-kid-1",
                        "lfi-enc-kid-1",
                        VALID_IBAN,
                        "Al Tariq Treasury Ops",
                        "Al Tariq Retail LLC",
                        "Al Tariq Merchant Settlement",
                        "EcommerceGoods",
                        300
                ),
                tppSigningKeys.getPrivate(),
                lfiEncryptionKeys.getPublic(),
                FIXED_NOW
        );
        assertEquals(5, encryptedPii.split("\\.", -1).length);

        NebrasLocalO3Toolkit.VerifiedPiiPayload decrypted = NebrasLocalO3Toolkit.decryptAndVerifyEncryptedPii(
                encryptedPii,
                lfiEncryptionKeys.getPrivate(),
                tppSigningKeys.getPublic(),
                ISSUER,
                FIXED_NOW
        );
        assertEquals(VALID_IBAN, decrypted.creditorIban());
        assertEquals("Al Tariq Treasury Ops", decrypted.userName());
        assertEquals("Al Tariq Retail LLC", decrypted.tradingName());
        assertEquals(ISSUER, decrypted.audience());

        // Step 2: Prepare Request Object JWT for PAR end-point
        String pkceChallenge = NebrasLocalO3Toolkit.computePkceS256Challenge(PKCE_VERIFIER);
        String parJwt = NebrasLocalO3Toolkit.prepareParRequestObjectJwt(
                new NebrasLocalO3Toolkit.ParRequestObjectRequest(
                        CLIENT_ID,
                        ISSUER,
                        "tpp-sig-kid-1",
                        "https://tpp.sandbox.example.test/callback",
                        "openid accounts payments",
                        "code",
                        "cns-sdk-par-001",
                        encryptedPii,
                        VALID_IBAN,
                        "Al Tariq Treasury Ops",
                        "Al Tariq Retail LLC",
                        pkceChallenge,
                        "state-sdk-1",
                        "nonce-sdk-1",
                        300
                ),
                tppSigningKeys.getPrivate(),
                FIXED_NOW
        );
        assertEquals(3, parJwt.split("\\.").length);
        assertTrue(NebrasLocalO3Toolkit.verifyParRequestObjectJwt(
                parJwt, tppSigningKeys.getPublic(), ISSUER, CLIENT_ID, FIXED_NOW));
        assertFalse(NebrasLocalO3Toolkit.verifyParRequestObjectJwt(
                parJwt, tppSigningKeys.getPublic(), "https://wrong.example.test", CLIENT_ID, FIXED_NOW));
        assertFalse(NebrasLocalO3Toolkit.verifyParRequestObjectJwt(
                parJwt, tppSigningKeys.getPublic(), ISSUER, CLIENT_ID, FIXED_NOW.plusSeconds(600)));

        // Step 3: Prepare Client Assertion (private_key_jwt)
        String clientAssertion = NebrasLocalO3Toolkit.prepareClientAssertionJwt(
                new NebrasLocalO3Toolkit.ClientAssertionRequest(
                        CLIENT_ID,
                        ISSUER,
                        "tpp-sig-kid-1",
                        300
                ),
                tppSigningKeys.getPrivate(),
                FIXED_NOW
        );
        assertEquals(3, clientAssertion.split("\\.").length);
        assertTrue(NebrasLocalO3Toolkit.verifyClientAssertionJwt(
                clientAssertion, tppSigningKeys.getPublic(), ISSUER, CLIENT_ID, FIXED_NOW));
        assertFalse(NebrasLocalO3Toolkit.verifyClientAssertionJwt(
                clientAssertion, tppSigningKeys.getPublic(), ISSUER, "wrong-client", FIXED_NOW));
    }

    @Test
    void validatesUaeIbanChecksumAndRejectsInvalidInputsFailClosed() {
        KeyPair tppKeys = NebrasLocalO3Toolkit.generateRsa2048KeyPair();
        KeyPair lfiKeys = NebrasLocalO3Toolkit.generateRsa2048KeyPair();

        assertTrue(NebrasLocalO3Toolkit.isValidUaeIban("AE070331234567890123456"));
        assertTrue(NebrasLocalO3Toolkit.isValidUaeIban("AE26 0211 0000 0023 0064 016"));
        assertFalse(NebrasLocalO3Toolkit.isValidUaeIban("AE990331234567890123456"));
        assertFalse(NebrasLocalO3Toolkit.isValidUaeIban("GB29NWBK60161331926819"));
        assertFalse(NebrasLocalO3Toolkit.isValidUaeIban(null));

        assertThrows(IllegalArgumentException.class, () -> NebrasLocalO3Toolkit.computePkceS256Challenge("too-short"));
        assertThrows(IllegalArgumentException.class, () -> NebrasLocalO3Toolkit.prepareEncryptedPii(
                new NebrasLocalO3Toolkit.PiiRequest(
                        CLIENT_ID, ISSUER, "kid1", "kid2",
                        "AE990331234567890123456", "User", "Trading", "Creditor", "EcommerceGoods", 300),
                tppKeys.getPrivate(), lfiKeys.getPublic(), FIXED_NOW));
        assertThrows(IllegalArgumentException.class, () -> NebrasLocalO3Toolkit.prepareClientAssertionJwt(
                new NebrasLocalO3Toolkit.ClientAssertionRequest(CLIENT_ID, "http://insecure.example.test", "kid1", 300),
                tppKeys.getPrivate(), FIXED_NOW));
        assertThrows(SecurityException.class, () -> NebrasLocalO3Toolkit.decryptAndVerifyEncryptedPii(
                "not.a.valid.jwe.token", lfiKeys.getPrivate(), tppKeys.getPublic(), ISSUER, FIXED_NOW));
    }
}
