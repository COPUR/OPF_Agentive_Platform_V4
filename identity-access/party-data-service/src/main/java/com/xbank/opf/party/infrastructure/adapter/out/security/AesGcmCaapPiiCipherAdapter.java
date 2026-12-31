package com.xbank.opf.party.infrastructure.adapter.out.security;

import com.xbank.opf.party.domain.port.out.CaapPiiCipherPort;
import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM compact JWE PII cipher adapter for Ozone Connect CAAP v2.1 using process-ephemeral key material.
 */
@Component
public class AesGcmCaapPiiCipherAdapter implements CaapPiiCipherPort {

    private final Fapi2JarmAndJweService jweService;
    private final SecretKey a256GcmKey;

    public AesGcmCaapPiiCipherAdapter() {
        this.jweService = new Fapi2JarmAndJweService();
        this.a256GcmKey = jweService.generateA256GcmKey();
    }

    @Override
    public String encryptPiiPayload(String plaintextJson) {
        return jweService.encryptJwePayload(plaintextJson, a256GcmKey);
    }

    @Override
    public String decryptPiiPayload(String compactJwe) {
        return jweService.decryptJwePayload(compactJwe, a256GcmKey);
    }
}
