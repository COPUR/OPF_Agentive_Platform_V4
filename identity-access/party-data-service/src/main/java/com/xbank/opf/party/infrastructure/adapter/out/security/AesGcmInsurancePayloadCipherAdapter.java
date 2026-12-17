package com.xbank.opf.party.infrastructure.adapter.out.security;

import com.xbank.opf.party.domain.port.out.InsurancePayloadCipherPort;
import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Encrypts sensitive insurance premium payloads as compact AES-256-GCM JWE tokens via Fapi2JarmAndJweService
 * and produces HMAC-SHA256 webhook signatures using process-ephemeral signing keys (zero hardcoded secrets).
 */
@Component
public class AesGcmInsurancePayloadCipherAdapter implements InsurancePayloadCipherPort {

    private final Fapi2JarmAndJweService jweService;
    private final SecretKey a256GcmKey;
    private final SecretKey webhookHmacKey;

    public AesGcmInsurancePayloadCipherAdapter() {
        this.jweService = new Fapi2JarmAndJweService();
        this.a256GcmKey = jweService.generateA256GcmKey();
        byte[] hmacBytes = new byte[32];
        new SecureRandom().nextBytes(hmacBytes);
        this.webhookHmacKey = new SecretKeySpec(hmacBytes, "HmacSHA256");
    }

    @Override
    public String encryptPremiumPayload(String plaintextJson) {
        return jweService.encryptJwePayload(plaintextJson, a256GcmKey);
    }

    @Override
    public String decryptPremiumPayload(String compactJwe) {
        return jweService.decryptJwePayload(compactJwe, a256GcmKey);
    }

    @Override
    public String signWebhookPayload(String canonicalPayload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(webhookHmacKey);
            byte[] signature = mac.doFinal(canonicalPayload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 webhook signing failed", ex);
        }
    }
}
