package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when the Open Finance payment initiation input-validation
 * preflight endpoint is invoked while the Layer 3 feature kill switch is disabled (OPF-155).
 */
public class PaymentInputValidationDisabledException extends RuntimeException {

    private final String reasonCode = "PAYMENT_INPUT_VALIDATION_DISABLED";

    public PaymentInputValidationDisabledException(String message) {
        super(message);
    }

    public String reasonCode() {
        return reasonCode;
    }
}
