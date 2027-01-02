package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable preflight input-validation report capturing deterministic field-level violations,
 * canonical normalized scope, redacted consent identifier, audit linkage, and W3C traceparent
 * correlation with zero repository I/O or state mutation (OPF-154).
 */
public record ConsentInputValidationReport(
        boolean valid,
        String operation,
        String consentId,
        String normalizedScope,
        int violationCount,
        List<ConsentInputViolation> violations,
        String primaryReasonCode,
        String auditId,
        String auditHash,
        String traceId,
        String traceparent,
        Instant evaluatedAt
) {
    public ConsentInputValidationReport {
        Objects.requireNonNull(operation, "operation is required");
        Objects.requireNonNull(primaryReasonCode, "primaryReasonCode is required");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt is required");
        violations = violations == null ? List.of() : List.copyOf(violations);
        if (violationCount != violations.size()) {
            throw new IllegalArgumentException("violationCount must match violations size");
        }
        if (valid != violations.isEmpty()) {
            throw new IllegalArgumentException("valid must equal violations.isEmpty()");
        }
        consentId = ConsentScopeTelemetryEvent.redactSensitive(consentId);
        normalizedScope = normalizedScope == null ? "" : normalizedScope.trim();
        auditId = auditId == null ? "" : auditId.trim();
        auditHash = auditHash == null ? "" : auditHash.trim();
        traceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        traceId = ConsentScopeTelemetryEvent.extractTraceId(traceparent);
    }

    public static ConsentInputValidationReport valid(
            String operation,
            String consentId,
            String normalizedScope,
            String auditId,
            String auditHash,
            String traceparent,
            Instant evaluatedAt
    ) {
        return new ConsentInputValidationReport(
                true,
                operation,
                consentId,
                normalizedScope,
                0,
                List.of(),
                "INPUT_VALID",
                auditId,
                auditHash,
                "",
                traceparent,
                evaluatedAt
        );
    }

    public static ConsentInputValidationReport invalid(
            String operation,
            String consentId,
            List<ConsentInputViolation> violations,
            String auditId,
            String auditHash,
            String traceparent,
            Instant evaluatedAt
    ) {
        if (violations == null || violations.isEmpty()) {
            throw new IllegalArgumentException("At least one violation is required for an invalid report");
        }
        List<ConsentInputViolation> copy = List.copyOf(violations);
        return new ConsentInputValidationReport(
                false,
                operation,
                consentId,
                "",
                copy.size(),
                copy,
                copy.get(0).code(),
                auditId,
                auditHash,
                "",
                traceparent,
                evaluatedAt
        );
    }
}
