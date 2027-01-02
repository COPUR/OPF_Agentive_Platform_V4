package com.xbank.opf.party.domain.model;

/**
 * Circuit breaker lifecycle states governing fail-closed recovery for Open Finance consent
 * enforcement downstream dependencies (OPF-145).
 */
public enum RecoveryCircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}
