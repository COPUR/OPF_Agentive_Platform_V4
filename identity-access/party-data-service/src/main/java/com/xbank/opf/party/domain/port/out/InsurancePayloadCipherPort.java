package com.xbank.opf.party.domain.port.out;

public interface InsurancePayloadCipherPort {

    String encryptPremiumPayload(String plaintextJson);

    String decryptPremiumPayload(String compactJwe);

    String signWebhookPayload(String canonicalPayload);
}
