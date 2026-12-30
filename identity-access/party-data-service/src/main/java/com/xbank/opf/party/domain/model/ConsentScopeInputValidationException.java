package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain input validation exception (HTTP 400 at the web adapter)
 * preserving compliance audit ID and tamper-evident chain hash (OPF-137).
 */
public class ConsentScopeInputValidationException extends ConsentScopeEnforcementException {

    private final String fieldName;

    public ConsentScopeInputValidationException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            String fieldName
    ) {
        super(reasonCode, message, auditId, entryHash);
        this.fieldName = fieldName;
    }

    public String fieldName() {
        return fieldName;
    }
}
