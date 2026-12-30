package com.xbank.opf.party.domain.model;

/**
 * Fail-closed optimistic concurrency conflict exception raised when a consent version or CAS
 * transition fails under concurrent access (OPF-139).
 */
public class ConsentScopeConcurrencyConflictException extends ConsentScopeEnforcementException {

    private final long expectedVersion;
    private final long actualVersion;

    public ConsentScopeConcurrencyConflictException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            long expectedVersion,
            long actualVersion
    ) {
        super(reasonCode, message, auditId, entryHash);
        this.expectedVersion = expectedVersion;
        this.actualVersion = actualVersion;
    }

    public long expectedVersion() {
        return expectedVersion;
    }

    public long actualVersion() {
        return actualVersion;
    }
}
