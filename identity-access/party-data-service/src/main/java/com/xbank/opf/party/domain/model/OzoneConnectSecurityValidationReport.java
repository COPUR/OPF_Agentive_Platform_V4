package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable evidence report produced by Nebras Ozone Connect Security Validation (pen-test) tests 1-4 (OPF-141).
 */
public record OzoneConnectSecurityValidationReport(
        String validationRunId,
        String idempotencyKey,
        String payloadFingerprint,
        OzoneConnectEnvironment environment,
        boolean allTestsPassed,
        boolean idempotentReplay,
        List<SecurityValidationCaseResult> results,
        String headAuditHash,
        Instant executedAt
) {
    public OzoneConnectSecurityValidationReport {
        Objects.requireNonNull(validationRunId, "validationRunId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(environment, "environment is required");
        results = results == null ? List.of() : List.copyOf(results);
        Objects.requireNonNull(headAuditHash, "headAuditHash is required");
        Objects.requireNonNull(executedAt, "executedAt is required");
    }

    public OzoneConnectSecurityValidationReport asIdempotentReplay(String currentHeadAuditHash) {
        return new OzoneConnectSecurityValidationReport(
                validationRunId,
                idempotencyKey,
                payloadFingerprint,
                environment,
                allTestsPassed,
                true,
                results,
                currentHeadAuditHash == null ? headAuditHash : currentHeadAuditHash,
                executedAt
        );
    }

    public record SecurityValidationCaseResult(
            String testId,
            String description,
            String simulatedSourceIp,
            String targetPath,
            int httpStatus,
            String outcomeCode,
            boolean passed,
            String auditHash
    ) {
    }
}
