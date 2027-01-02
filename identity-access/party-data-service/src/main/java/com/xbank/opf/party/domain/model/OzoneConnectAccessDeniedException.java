package com.xbank.opf.party.domain.model;

import java.util.Objects;

/**
 * Fail-closed domain exception thrown whenever an Ozone Connect request violates the mandatory
 * API Hub egress IP allowlist, direct-origin isolation, mTLS requirement, API Hub identity pinning,
 * or idempotency payload invariants (OPF-141).
 */
public final class OzoneConnectAccessDeniedException extends RuntimeException {

    private final String reasonCode;
    private final int httpStatus;
    private final String auditId;
    private final long auditSequence;
    private final String auditHash;

    public OzoneConnectAccessDeniedException(
            String reasonCode,
            String message,
            int httpStatus,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
        super(Objects.requireNonNull(message, "message is required"));
        this.reasonCode = Objects.requireNonNull(reasonCode, "reasonCode is required");
        this.httpStatus = httpStatus;
        this.auditId = Objects.requireNonNull(auditId, "auditId is required");
        this.auditSequence = auditSequence;
        this.auditHash = Objects.requireNonNull(auditHash, "auditHash is required");
    }

    public String reasonCode() {
        return reasonCode;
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
