package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception carrying compliance audit ID and tamper-evident chain hash (OPF-134).
 */
public class ConsentScopeEnforcementException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;
    private final String entryHash;

    public ConsentScopeEnforcementException(String reasonCode, String message, String auditId, String entryHash) {
        super(message);
        this.reasonCode = reasonCode;
        this.auditId = auditId;
        this.entryHash = entryHash;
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
}
