package com.xbank.opf.party.domain.port.out;

/**
 * Outbound cryptographic port for compact AES-256-GCM JWE PII payloads exchanged with Nebras CAAP.
 */
public interface CaapPiiCipherPort {

    String encryptPiiPayload(String plaintextJson);

    String decryptPiiPayload(String compactJwe);
}
