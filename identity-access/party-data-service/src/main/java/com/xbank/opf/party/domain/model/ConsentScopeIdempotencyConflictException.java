package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain conflict exception raised when a client reuses an Idempotency-Key with a
 * different canonical request payload fingerprint or while an identical request is in flight (OPF-149).
 */
public class ConsentScopeIdempotencyConflictException extends ConsentScopeEnforcementException {

    private final String idempotencyKey;
    private final String expectedFingerprint;
    private final String actualFingerprint;

    public ConsentScopeIdempotencyConflictException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            String idempotencyKey,
            String expectedFingerprint,
            String actualFingerprint,
            String traceparent
    ) {
        super(reasonCode, message, auditId, entryHash, traceparent);
        this.idempotencyKey = idempotencyKey == null ? "" : idempotencyKey;
        this.expectedFingerprint = expectedFingerprint == null ? "" : expectedFingerprint;
        this.actualFingerprint = actualFingerprint == null ? "" : actualFingerprint;
    }

    public String idempotencyKey() {
        return idempotencyKey;
    }

    public String expectedFingerprint() {
        return expectedFingerprint;
    }

    public String actualFingerprint() {
        return actualFingerprint;
    }
}
