package com.xbank.opf.party.domain.model;

/**
 * Domain exception representing a fail-closed rejection on Project Aperta roadmap governance (OPF-77).
 */
public final class ApertaRoadmapException extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;
    private final String auditId;
    private final long auditSequence;
    private final String auditHash;

    public ApertaRoadmapException(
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
