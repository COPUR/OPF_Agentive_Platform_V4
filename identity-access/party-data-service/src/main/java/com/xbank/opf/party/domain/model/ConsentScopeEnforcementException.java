package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception carrying compliance audit ID, tamper-evident chain hash,
 * classified failure taxonomy, retryability, and W3C traceparent correlation (OPF-134, OPF-147).
 */
public class ConsentScopeEnforcementException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;
    private final String entryHash;
    private final ConsentEnforcementFailureCategory failureCategory;
    private final boolean retryable;
    private final String traceparent;

    public ConsentScopeEnforcementException(String reasonCode, String message, String auditId, String entryHash) {
        this(reasonCode, message, auditId, entryHash, null);
    }

    public ConsentScopeEnforcementException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            String traceparent
    ) {
        super(message);
        this.reasonCode = reasonCode;
        this.auditId = auditId;
        this.entryHash = entryHash;
        this.failureCategory = ConsentEnforcementFailureCategory.classify(reasonCode);
        this.retryable = this.failureCategory.retryable();
        this.traceparent = ConsentScopeTelemetryEvent.isValidTraceparent(traceparent)
                ? traceparent.trim().toLowerCase(java.util.Locale.ROOT)
                : "";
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

    public ConsentEnforcementFailureCategory failureCategory() {
        return failureCategory;
    }

    public boolean retryable() {
        return retryable;
    }

    public String traceparent() {
        return traceparent;
    }

    public String traceId() {
        return ConsentScopeTelemetryEvent.extractTraceId(traceparent);
    }
}
