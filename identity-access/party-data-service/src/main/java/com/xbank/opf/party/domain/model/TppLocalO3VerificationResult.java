package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Cryptographic verification outcome for OPF local O3 TPP sandbox artifacts (OPF-142).
 */
public record TppLocalO3VerificationResult(
        String verificationId,
        boolean allValid,
        boolean encryptedPiiValid,
        boolean parRequestObjectValid,
        boolean clientAssertionValid,
        boolean audMatchesIssuer,
        boolean timeClaimsValid,
        boolean creditorIbanValid,
        boolean userAndTradingNameValid,
        int hostedO3CallsCount,
        String failureReason,
        String auditHash,
        Instant verifiedAt
) {
}
