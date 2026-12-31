package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * BIAN Authentication Challenge Control Record for Nebras CAAP user authentication (UAE PASS push or FIDO2 biometric).
 */
public record CaapChallenge(
        String challengeId,
        String consentId,
        String customerId,
        String challengeChannel,
        CaapOperationStatus status,
        String verificationAssertion,
        Instant createdAt,
        Instant expiresAt,
        Instant completedAt
) {
    public CaapChallenge evaluateExpiry(Instant now) {
        if (status == CaapOperationStatus.INITIATED && !now.isBefore(expiresAt)) {
            return new CaapChallenge(
                    challengeId,
                    consentId,
                    customerId,
                    challengeChannel,
                    CaapOperationStatus.EXPIRED,
                    verificationAssertion,
                    createdAt,
                    expiresAt,
                    now
            );
        }
        return this;
    }

    public CaapChallenge markVerified(String assertion, Instant now) {
        return new CaapChallenge(
                challengeId,
                consentId,
                customerId,
                challengeChannel,
                CaapOperationStatus.VERIFIED,
                assertion,
                createdAt,
                expiresAt,
                now
        );
    }
}
