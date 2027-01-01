package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception for OPF TPP sandbox local O3 operations (OPF-142).
 */
public final class TppLocalO3Exception extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;
    private final String auditId;
    private final long auditSequence;
    private final String auditHash;

    public TppLocalO3Exception(
            String errorCode,
            int httpStatus,
            String message,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.auditId = auditId;
        this.auditSequence = auditSequence;
        this.auditHash = auditHash;
    }

    public String errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String auditId() {
        return auditId;
    }

    public long auditSequence() {
        return auditSequence;
    }

    public String auditHash() {
        return auditHash;
    }
}
