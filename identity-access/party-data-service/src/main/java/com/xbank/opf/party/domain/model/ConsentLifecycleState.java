package com.xbank.opf.party.domain.model;

/**
 * Explicit BIAN Control Record lifecycle states for Ozone Connect v2.1 consent events.
 */
public enum ConsentLifecycleState {
    CREATED,
    AUTHORISED,
    REJECTED,
    EXPIRED,
    REVOKED;

    public boolean canTransitionTo(ConsentLifecycleState next) {
        return switch (this) {
            case CREATED -> next == AUTHORISED || next == REJECTED || next == EXPIRED || next == REVOKED;
            case AUTHORISED -> next == EXPIRED || next == REVOKED;
            case REJECTED, EXPIRED, REVOKED -> false;
        };
    }
}
