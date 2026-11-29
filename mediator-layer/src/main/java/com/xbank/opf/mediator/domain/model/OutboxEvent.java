package com.xbank.opf.mediator.domain.model;

import java.time.Instant;
import java.util.Objects;

public record OutboxEvent(
        String eventId,
        String aggregateId,
        String eventType,
        String idempotencyKey,
        String payload,
        String traceId,
        long epoch,
        OutboxEventStatus status,
        int retryCount,
        int maxRetries,
        String lastError,
        Instant createdAt,
        Instant publishedAt
) {
    public OutboxEvent {
        eventId = requireText(eventId, "eventId");
        aggregateId = requireText(aggregateId, "aggregateId");
        eventType = requireText(eventType, "eventType");
        idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        payload = requireText(payload, "payload");
        traceId = requireText(traceId, "traceId");
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch cannot be negative");
        }
        Objects.requireNonNull(status, "status is required");
        if (retryCount < 0) {
            throw new IllegalArgumentException("retryCount cannot be negative");
        }
        if (maxRetries <= 0) {
            throw new IllegalArgumentException("maxRetries must be positive");
        }
        Objects.requireNonNull(createdAt, "createdAt is required");
    }

    public static OutboxEvent pending(
            String eventId,
            String aggregateId,
            String eventType,
            String idempotencyKey,
            String payload,
            String traceId,
            long epoch,
            int maxRetries,
            Instant now
    ) {
        return new OutboxEvent(
                eventId,
                aggregateId,
                eventType,
                idempotencyKey,
                payload,
                traceId,
                epoch,
                OutboxEventStatus.PENDING,
                0,
                maxRetries,
                null,
                now,
                null
        );
    }

    public OutboxEvent markPublished(Instant now) {
        Objects.requireNonNull(now, "publishedAt is required");
        return new OutboxEvent(
                eventId,
                aggregateId,
                eventType,
                idempotencyKey,
                payload,
                traceId,
                epoch,
                OutboxEventStatus.PUBLISHED,
                retryCount,
                maxRetries,
                null,
                createdAt,
                now
        );
    }

    public OutboxEvent recordFailure(String errorMessage) {
        int nextRetryCount = retryCount + 1;
        OutboxEventStatus nextStatus = nextRetryCount >= maxRetries
                ? OutboxEventStatus.DEAD_LETTERED
                : OutboxEventStatus.FAILED;
        String safeError = (errorMessage == null || errorMessage.isBlank())
                ? "Outbox publish failure"
                : errorMessage.trim();
        return new OutboxEvent(
                eventId,
                aggregateId,
                eventType,
                idempotencyKey,
                payload,
                traceId,
                epoch,
                nextStatus,
                nextRetryCount,
                maxRetries,
                safeError,
                createdAt,
                null
        );
    }

    public boolean isDispatchable() {
        return status == OutboxEventStatus.PENDING || status == OutboxEventStatus.FAILED;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
