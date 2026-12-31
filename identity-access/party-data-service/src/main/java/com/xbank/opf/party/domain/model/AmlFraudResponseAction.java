package com.xbank.opf.party.domain.model;

/**
 * Explicit post-detection compliance / fraud response actions on held payments.
 */
public enum AmlFraudResponseAction {
    COMPLETE_STEP_UP,
    APPROVE_REVIEW,
    BLOCK_PAYMENT
}
