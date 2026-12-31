package com.xbank.opf.party.domain.model;

/**
 * Explicit BIAN Control Record states for Ozone Connect CAAP v2.1 registration, consent augmentation, and challenge records.
 */
public enum CaapOperationStatus {
    INITIATED,
    ACTIVE,
    DEREGISTERED,
    AUGMENTED,
    VERIFIED,
    FAILED,
    EXPIRED
}
