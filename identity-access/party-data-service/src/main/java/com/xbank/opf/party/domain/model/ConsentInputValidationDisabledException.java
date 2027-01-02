package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when the Open Finance consent input validation
 * preflight endpoint is invoked while the Layer 3 feature kill switch is disabled (OPF-154).
 */
public class ConsentInputValidationDisabledException extends RuntimeException {

    private final String reasonCode = "CONSENT_INPUT_VALIDATION_DISABLED";

    public ConsentInputValidationDisabledException(String message) {
        super(message);
    }

    public String reasonCode() {
        return reasonCode;
    }
}
