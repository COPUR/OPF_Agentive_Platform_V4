package com.xbank.opf.party.domain.port.out;

/**
 * Outbound cryptographic port for UAE BioPay signed (JWS) and encrypted (AES-256-GCM JWE) payloads.
 */
public interface BioPayCryptoPort {

    String encryptPayload(String plaintextJson);

    String decryptPayload(String compactJwe);

    String signDetachedPayload(String canonicalPayload);

    boolean verifyDetachedSignature(String canonicalPayload, String signature);
}
