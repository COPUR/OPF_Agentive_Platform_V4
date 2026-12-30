package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception carrying compliance audit ID, tamper-evident chain hash,
 * and idempotency conflict classification (OPF-130, OPF-134).
 */
public class ConsentScopeEnforcementException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;
    private final String entryHash;
    private final boolean conflict;

    public ConsentScopeEnforcementException(String reasonCode, String message, String auditId, String entryHash) {
        this(reasonCode, message, auditId, entryHash, false);
    }

    public ConsentScopeEnforcementException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            boolean conflict
    ) {
        super(message);
        this.reasonCode = reasonCode;
        this.auditId = auditId;
        this.entryHash = entryHash;
        this.conflict = conflict;
    }

    public String reasonCode() {
        return reasonCode;
    }

    public String auditId() {
        return auditId;
    }

    public String entryHash() {
        return entryHash;
    }

    public boolean isConflict() {
        return conflict;
    }
}
