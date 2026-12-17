package com.xbank.opf.party.infrastructure.adapter.out.security;

import com.xbank.opf.party.domain.port.out.WebhookSignerPort;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Generates unpadded Base64URL HMAC-SHA256 webhook signatures using a process-ephemeral key
 * (zero hardcoded secrets).
 */
@Component
public class HmacWebhookSignerAdapter implements WebhookSignerPort {

    private final SecretKey hmacKey;

    public HmacWebhookSignerAdapter() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        this.hmacKey = new SecretKeySpec(raw, "HmacSHA256");
    }

    @Override
    public String signPayload(String signingKeyAlias, String canonicalPayload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(hmacKey);
            byte[] sig = mac.doFinal((signingKeyAlias + ":" + canonicalPayload).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 signing failed", ex);
        }
    }
}
