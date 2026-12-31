package com.xbank.opf.party.infrastructure.adapter.out.security;

import com.xbank.opf.party.domain.port.out.BioPayCryptoPort;
import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.util.Base64;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * Cryptographic adapter providing AES-256-GCM compact JWE encryption/decryption and RSA-2048 SHA256withRSA
 * detached JWS signing/verification for OPF-69 BioPay draft stubs using process-ephemeral key material.
 */
@Component
public class AesGcmJwsBioPayCryptoAdapter implements BioPayCryptoPort {

    private static final Base64.Encoder B64U = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64U_DEC = Base64.getUrlDecoder();
    private static final String PROTECTED_JWS_HEADER =
            B64U.encodeToString("{\"alg\":\"RS256\",\"b64\":false,\"crit\":[\"b64\"]}".getBytes(StandardCharsets.UTF_8));

    private final Fapi2JarmAndJweService jweService;
    private final SecretKey a256GcmKey;
    private final KeyPair jwsKeyPair;

    public AesGcmJwsBioPayCryptoAdapter() {
        this.jweService = new Fapi2JarmAndJweService();
        this.a256GcmKey = jweService.generateA256GcmKey();
        this.jwsKeyPair = jweService.generateEphemeralRsaKeyPair();
    }

    @Override
    public String encryptPayload(String plaintextJson) {
        return jweService.encryptJwePayload(plaintextJson, a256GcmKey);
    }

    @Override
    public String decryptPayload(String compactJwe) {
        return jweService.decryptJwePayload(compactJwe, a256GcmKey);
    }

    @Override
    public String signDetachedPayload(String canonicalPayload) {
        try {
            String signingInput = PROTECTED_JWS_HEADER + "." + canonicalPayload;
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initSign(jwsKeyPair.getPrivate());
            sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return PROTECTED_JWS_HEADER + ".." + B64U.encodeToString(sig.sign());
        } catch (Exception ex) {
            throw new IllegalStateException("BioPay detached JWS signing failed", ex);
        }
    }

    @Override
    public boolean verifyDetachedSignature(String canonicalPayload, String detachedJws) {
        if (canonicalPayload == null || detachedJws == null) {
            return false;
        }
        String[] parts = detachedJws.split("\\.", -1);
        if (parts.length != 3 || parts[0].isBlank() || !parts[1].isEmpty() || parts[2].isBlank()) {
            return false;
        }
        try {
            String signingInput = parts[0] + "." + canonicalPayload;
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(jwsKeyPair.getPublic());
            sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return sig.verify(B64U_DEC.decode(parts[2]));
        } catch (Exception ex) {
            return false;
        }
    }
}
