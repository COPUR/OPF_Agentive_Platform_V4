package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when the consent scope idempotency feature kill switch
 * ({@code opf.consent-idempotency.enabled=false}) is disabled while a caller requests idempotent
 * execution or inspection (OPF-149).
 */
public class ConsentIdempotencyDisabledException extends RuntimeException {

    private static final String REASON_CODE = "CONSENT_IDEMPOTENCY_DISABLED";

    public ConsentIdempotencyDisabledException(String message) {
        super(message);
    }

    public String reasonCode() {
        return REASON_CODE;
    }
}
