package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable preflight payment input-validation report capturing deterministic field-level violations,
 * masked creditor IBAN (zero raw IBAN PII leakage), normalized ISO 4217 currency, canonical SHA-256
 * payload fingerprint, audit linkage, and W3C traceparent correlation with zero repository I/O (OPF-155).
 */
public record PaymentInputValidationReport(
        boolean valid,
        String consentId,
        String maskedCreditorAccount,
        String normalizedCurrency,
        String payloadFingerprint,
        int violationCount,
        List<PaymentInputViolation> violations,
        String primaryReasonCode,
        String auditId,
        String auditHash,
        String traceId,
        String traceparent,
        Instant evaluatedAt
) {
    public PaymentInputValidationReport {
        Objects.requireNonNull(primaryReasonCode, "primaryReasonCode is required");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt is required");
        violations = violations == null ? List.of() : List.copyOf(violations);
        if (violationCount != violations.size()) {
            throw new IllegalArgumentException("violationCount must match violations size");
        }
        if (valid != violations.isEmpty()) {
            throw new IllegalArgumentException("valid must equal violations.isEmpty()");
        }
        consentId = PaymentBindingTelemetryEvent.redactSensitive(consentId);
        maskedCreditorAccount = maskedCreditorAccount == null ? "" : maskedCreditorAccount.trim();
        normalizedCurrency = normalizedCurrency == null ? "" : normalizedCurrency.trim();
        payloadFingerprint = payloadFingerprint == null ? "" : payloadFingerprint.trim();
        auditId = auditId == null ? "" : auditId.trim();
        auditHash = auditHash == null ? "" : auditHash.trim();
        traceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        traceId = PaymentBindingTelemetryEvent.extractTraceId(traceparent);
    }

    public static PaymentInputValidationReport valid(
            String consentId,
            String maskedCreditorAccount,
            String normalizedCurrency,
            String payloadFingerprint,
            String auditId,
            String auditHash,
            String traceparent,
            Instant evaluatedAt
    ) {
        return new PaymentInputValidationReport(
                true,
                consentId,
                maskedCreditorAccount,
                normalizedCurrency,
                payloadFingerprint,
                0,
                List.of(),
                "PAYMENT_INPUT_VALID",
                auditId,
                auditHash,
                "",
                traceparent,
                evaluatedAt
        );
    }

    public static PaymentInputValidationReport invalid(
            String consentId,
            List<PaymentInputViolation> violations,
            String auditId,
            String auditHash,
            String traceparent,
            Instant evaluatedAt
    ) {
        if (violations == null || violations.isEmpty()) {
            throw new IllegalArgumentException("At least one violation is required for an invalid report");
        }
        List<PaymentInputViolation> copy = List.copyOf(violations);
        return new PaymentInputValidationReport(
                false,
                consentId,
                "",
                "",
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
