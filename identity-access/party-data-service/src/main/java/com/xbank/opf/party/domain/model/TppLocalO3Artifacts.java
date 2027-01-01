package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Immutable output bundle of OPF's local TPP sandbox O3 cryptographic preparation (OPF-142).
 */
public record TppLocalO3Artifacts(
        String preparationId,
        String idempotencyKey,
        String payloadFingerprint,
        String specRelease,
        TppO3ExecutionMode executionMode,
        int hostedO3CallsCount,
        String clientId,
        String issuer,
        String signingKid,
        String lfiEncryptionKid,
        String consentId,
        String pkceCodeChallenge,
        String encryptedPiiJwe,
        String parRequestObjectJwt,
        String clientAssertionJwt,
        List<TppO3StepType> executedSteps,
        boolean idempotentReplay,
        String auditHash,
        Instant preparedAt
) {

    public TppLocalO3Artifacts {
        executedSteps = executedSteps == null ? List.of() : List.copyOf(executedSteps);
    }

    public TppLocalO3Artifacts asReplay() {
        return new TppLocalO3Artifacts(
                preparationId,
                idempotencyKey,
                payloadFingerprint,
                specRelease,
                executionMode,
                hostedO3CallsCount,
                clientId,
                issuer,
                signingKid,
                lfiEncryptionKid,
                consentId,
                pkceCodeChallenge,
                encryptedPiiJwe,
                parRequestObjectJwt,
                clientAssertionJwt,
                executedSteps,
                true,
                auditHash,
                preparedAt
        );
    }
}
