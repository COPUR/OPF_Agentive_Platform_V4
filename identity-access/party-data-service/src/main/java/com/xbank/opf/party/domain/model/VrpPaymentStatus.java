package com.xbank.opf.party.domain.model;

/**
 * Lifecycle states for an OF-J2 Variable Recurring Payment (VRP) bill or subscription execution.
 */
public enum VrpPaymentStatus {
    AWAITING_HITL,
    SETTLED,
    REFUNDED,
    DISPUTED
}
