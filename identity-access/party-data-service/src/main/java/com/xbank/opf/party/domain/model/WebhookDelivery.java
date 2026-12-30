package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

public record WebhookDelivery(
        String deliveryId,
        String subscriptionId,
        String consentId,
        String ceId,
        String ceType,
        String traceparent,
        String mandateId,
        String payloadJson,
        String hmacSignature,
        WebhookDeliveryStatus status,
        int attemptCount,
        int lastHttpStatus,
        String lastError,
        Instant nextRetryAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public WebhookDelivery {
        deliveryId = requireNonBlank(deliveryId, "deliveryId");
        subscriptionId = requireNonBlank(subscriptionId, "subscriptionId");
        consentId = requireNonBlank(consentId, "consentId");
        ceId = requireNonBlank(ceId, "ceId");
        ceType = requireNonBlank(ceType, "ceType");
        traceparent = requireNonBlank(traceparent, "traceparent");
        payloadJson = requireNonBlank(payloadJson, "payloadJson");
        hmacSignature = requireNonBlank(hmacSignature, "hmacSignature");
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        if (attemptCount < 1) {
            throw new IllegalArgumentException("attemptCount must be >= 1");
        }
        if (createdAt == null || updatedAt == null) {
            throw new IllegalArgumentException("Delivery timestamps are required");
        }
    }

    public static WebhookDelivery createInitial(
            String deliveryId,
            String subscriptionId,
            String consentId,
            String ceId,
            String ceType,
            String traceparent,
            String mandateId,
            String payloadJson,
            String hmacSignature,
            boolean delivered,
            int httpStatus,
            String detail,
            int maxRetryAttempts,
            Instant now
    ) {
        String effectiveTrace = (traceparent == null || traceparent.isBlank())
                ? "00-" + sha256Hex(ceId).substring(0, 32) + "-0000000000000001-01"
                : traceparent.trim();
        WebhookDeliveryStatus nextStatus;
        Instant retryAt;
        if (delivered) {
            nextStatus = WebhookDeliveryStatus.DELIVERED;
            retryAt = null;
        } else if (maxRetryAttempts <= 1) {
            nextStatus = WebhookDeliveryStatus.DEAD_LETTER;
            retryAt = null;
        } else {
            nextStatus = WebhookDeliveryStatus.RETRY_SCHEDULED;
            retryAt = now.plus(30, ChronoUnit.SECONDS);
        }
        return new WebhookDelivery(
                deliveryId,
                subscriptionId,
                consentId,
                ceId,
                ceType,
                effectiveTrace,
                mandateId == null || mandateId.isBlank() ? null : mandateId.trim(),
                payloadJson,
                hmacSignature,
                nextStatus,
                1,
                httpStatus,
                delivered ? null : detail,
                retryAt,
                1L,
                now,
                now
        );
    }

    public void ensureRetryable() {
        if (status != WebhookDeliveryStatus.RETRY_SCHEDULED) {
            throw new WebhookStateConflictException(
                    "Webhook retry requires RETRY_SCHEDULED status (current=" + status + "): " + deliveryId);
        }
    }

    public WebhookDelivery applyRetryOutcome(
            boolean delivered,
            int httpStatus,
            String detail,
            int maxRetryAttempts,
            Instant now
    ) {
        ensureRetryable();
        int nextAttempt = attemptCount + 1;
        WebhookDeliveryStatus nextStatus;
        Instant retryAt;
        if (delivered) {
            nextStatus = WebhookDeliveryStatus.DELIVERED;
            retryAt = null;
        } else if (nextAttempt >= maxRetryAttempts) {
            nextStatus = WebhookDeliveryStatus.DEAD_LETTER;
            retryAt = null;
        } else {
            nextStatus = WebhookDeliveryStatus.RETRY_SCHEDULED;
            long backoffSeconds = 30L * (1L << Math.min(attemptCount, 6));
            retryAt = now.plus(backoffSeconds, ChronoUnit.SECONDS);
        }
        return new WebhookDelivery(
                deliveryId,
                subscriptionId,
                consentId,
                ceId,
                ceType,
                traceparent,
                mandateId,
                payloadJson,
                hmacSignature,
                nextStatus,
                nextAttempt,
                httpStatus,
                delivered ? null : detail,
                retryAt,
                version + 1,
                createdAt,
                now
        );
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String sha256Hex(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
