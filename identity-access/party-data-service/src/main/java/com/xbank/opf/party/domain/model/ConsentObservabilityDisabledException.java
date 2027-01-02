package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception thrown when consent observability diagnostics are disabled via
 * the Layer 3 feature flag / kill switch (OPF-147).
 */
public class ConsentObservabilityDisabledException extends RuntimeException {

    private static final String REASON_CODE = "CONSENT_OBSERVABILITY_DISABLED";

    public ConsentObservabilityDisabledException(String message) {
        super(message);
    }

    public String reasonCode() {
        return REASON_CODE;
    }
}
