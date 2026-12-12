package com.xbank.opf.acl.domain.model;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;

import java.time.Instant;

public record AclEvidenceEvent(
        AclEvidenceOutcome outcome,
        String accountId,
        String consentId,
        String tppId,
        AclTraceContext traceContext,
        String source,
        String reasonCode,
        String message,
        Instant recordedAt
) {
    public AclEvidenceEvent {
        if (outcome == null) {
            throw new IllegalArgumentException("outcome is required");
        }
        traceContext = traceContext == null ? AclTraceContext.unknown() : traceContext;
        source = normalize(source, "UNKNOWN");
        reasonCode = normalize(reasonCode, "NONE");
        message = normalize(message, "");
        recordedAt = recordedAt == null ? Instant.now() : recordedAt;
    }

    public static AclEvidenceEvent permitted(
            ProviderAccountQueryCommand command,
            String source,
            String message
    ) {
        return fromCommand(AclEvidenceOutcome.PERMITTED, command, source, "PERMIT", message);
    }

    public static AclEvidenceEvent denied(
            ProviderAccountQueryCommand command,
            String reasonCode,
            String message
    ) {
        return fromCommand(AclEvidenceOutcome.BUSINESS_REJECTED, command, "POLICY", reasonCode, message);
    }

    public static AclEvidenceEvent fallback(
            ProviderAccountQueryCommand command,
            String reasonCode,
            String message
    ) {
        return fromCommand(AclEvidenceOutcome.TECHNICAL_FALLBACK, command, "SILVER_COPY", reasonCode, message);
    }

    public static AclEvidenceEvent unavailable(
            ProviderAccountQueryCommand command,
            String reasonCode,
            String message
    ) {
        return fromCommand(AclEvidenceOutcome.TECHNICAL_UNAVAILABLE, command, "BAAS_PROVIDER", reasonCode, message);
    }

    public static AclEvidenceEvent paymentSubmitted(
            ProviderPaymentCommand command,
            String source,
            String message
    ) {
        return fromPaymentCommand(AclEvidenceOutcome.PERMITTED, command, source, "PAYMENT_SUBMITTED", message);
    }

    public static AclEvidenceEvent paymentDenied(
            ProviderPaymentCommand command,
            String reasonCode,
            String message
    ) {
        return fromPaymentCommand(AclEvidenceOutcome.BUSINESS_REJECTED, command, "POLICY", reasonCode, message);
    }

    public static AclEvidenceEvent paymentUnavailable(
            ProviderPaymentCommand command,
            String reasonCode,
            String message
    ) {
        return fromPaymentCommand(AclEvidenceOutcome.TECHNICAL_UNAVAILABLE, command, "BAAS_PROVIDER", reasonCode, message);
    }

    public static AclEvidenceEvent sliceEvent(
            AclEvidenceOutcome outcome,
            String resourceId,
            String consentId,
            String tppId,
            AclTraceContext traceContext,
            String source,
            String reasonCode,
            String message
    ) {
        return new AclEvidenceEvent(
                outcome,
                resourceId,
                consentId,
                tppId,
                traceContext,
                source,
                reasonCode,
                message,
                Instant.now()
        );
    }

    private static AclEvidenceEvent fromPaymentCommand(
            AclEvidenceOutcome outcome,
            ProviderPaymentCommand command,
            String source,
            String reasonCode,
            String message
    ) {
        return new AclEvidenceEvent(
                outcome,
                command.sourceAccountId(),
                command.consentId(),
                command.tppId(),
                command.traceContext(),
                source,
                reasonCode,
                message,
                Instant.now()
        );
    }

    private static AclEvidenceEvent fromCommand(
            AclEvidenceOutcome outcome,
            ProviderAccountQueryCommand command,
            String source,
            String reasonCode,
            String message
    ) {
        return new AclEvidenceEvent(
                outcome,
                command.accountId(),
                command.consentId(),
                command.tppId(),
                command.traceContext(),
                source,
                reasonCode,
                message,
                Instant.now()
        );
    }

    private static String normalize(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }
}
