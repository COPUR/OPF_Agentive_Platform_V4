package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception thrown when payment initiation consent binding observability
 * diagnostics are disabled via the Layer 3 feature flag / kill switch (OPF-148).
 */
public class PaymentBindingObservabilityDisabledException extends RuntimeException {

    private static final String REASON_CODE = "PAYMENT_OBSERVABILITY_DISABLED";

    public PaymentBindingObservabilityDisabledException(String message) {
        super(message);
    }

    public String reasonCode() {
        return REASON_CODE;
    }
}
