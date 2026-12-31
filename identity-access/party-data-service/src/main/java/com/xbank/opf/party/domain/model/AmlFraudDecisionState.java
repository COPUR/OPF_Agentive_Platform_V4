package com.xbank.opf.party.domain.model;

/**
 * Explicit BIAN Control Record states for real-time AML/fraud payment risk evaluation and response steps.
 */
public enum AmlFraudDecisionState {
    EVALUATED_ALLOW,
    HELD_STEP_UP_AUTH,
    HELD_COMPLIANCE_REVIEW,
    CLEARED_AFTER_RESPONSE,
    BLOCKED_REJECTED;

    public boolean isSettlementPermitted() {
        return this == EVALUATED_ALLOW || this == CLEARED_AFTER_RESPONSE;
    }
}
