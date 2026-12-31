package com.xbank.opf.party.domain.model;

/**
 * Explicit BIAN Control Record states for staged release rollout and automatic SLO-breach rollback.
 */
public enum RolloutStageState {
    STABLE_IDLE,
    STAGE_1_PCT,
    STAGE_10_PCT,
    STAGE_100_PCT,
    ROLLED_BACK;

    public boolean isReleaseActive() {
        return this == STAGE_1_PCT || this == STAGE_10_PCT || this == STAGE_100_PCT;
    }

    public boolean canTransitionTo(RolloutStageState target) {
        if (target == null) {
            return false;
        }
        return switch (this) {
            case STABLE_IDLE -> target == STAGE_1_PCT;
            case STAGE_1_PCT -> target == STAGE_10_PCT || target == ROLLED_BACK;
            case STAGE_10_PCT -> target == STAGE_100_PCT || target == ROLLED_BACK;
            case STAGE_100_PCT -> target == STABLE_IDLE || target == ROLLED_BACK;
            case ROLLED_BACK -> target == STAGE_1_PCT || target == STABLE_IDLE;
        };
    }
}
