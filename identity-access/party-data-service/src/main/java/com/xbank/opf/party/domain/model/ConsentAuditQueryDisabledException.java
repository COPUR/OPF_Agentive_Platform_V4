package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when the consent scope audit query kill switch
 * ({@code opf.consent-audit.query-enabled=false}) is disabled while audit recording continues (OPF-152).
 */
public class ConsentAuditQueryDisabledException extends RuntimeException {

    private static final String REASON_CODE = "CONSENT_AUDIT_QUERY_DISABLED";
    private final String traceparent;

    public ConsentAuditQueryDisabledException(String message) {
        this(message, null);
    }

    public ConsentAuditQueryDisabledException(String message, String traceparent) {
        super(message);
        this.traceparent = traceparent;
    }

    public String reasonCode() {
        return REASON_CODE;
    }

    public String traceparent() {
        return traceparent;
    }
}
