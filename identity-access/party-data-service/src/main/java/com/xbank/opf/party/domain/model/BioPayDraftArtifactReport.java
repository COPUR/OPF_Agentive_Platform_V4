package com.xbank.opf.party.domain.model;

/**
 * Deterministic verification verdict for OPF-69 UAE BioPay v2.2-alpha1 design note and OpenAPI 3.1 contract stub.
 */
public record BioPayDraftArtifactReport(
        boolean draftMarked,
        boolean signedAndEncryptedModelled,
        boolean zeroBiometricPolicyVerified,
        boolean allPaymentRailsCovered,
        boolean roleGuardDocumented,
        String sha256
) {}
