package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.model.OutboxEventStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "mediator_outbox_events")
class OutboxEventJpaEntity {

    @Id
    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "aggregate_id", nullable = false, length = 128)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "payload", nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "trace_id", nullable = false, length = 128)
    private String traceId;

    @Column(name = "epoch", nullable = false)
    private long epoch;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private OutboxEventStatus status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "max_retries", nullable = false)
    private int maxRetries;

    @Column(name = "last_error", length = 1024)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEventJpaEntity() {
    }

    static OutboxEventJpaEntity fromDomain(OutboxEvent domain) {
        OutboxEventJpaEntity entity = new OutboxEventJpaEntity();
        entity.eventId = domain.eventId();
        entity.aggregateId = domain.aggregateId();
        entity.eventType = domain.eventType();
        entity.idempotencyKey = domain.idempotencyKey();
        entity.payload = domain.payload();
        entity.traceId = domain.traceId();
        entity.epoch = domain.epoch();
        entity.status = domain.status();
        entity.retryCount = domain.retryCount();
        entity.maxRetries = domain.maxRetries();
        entity.lastError = domain.lastError();
        entity.createdAt = domain.createdAt();
        entity.publishedAt = domain.publishedAt();
        return entity;
    }

    OutboxEvent toDomain() {
        return new OutboxEvent(
                eventId,
                aggregateId,
                eventType,
                idempotencyKey,
                payload,
                traceId,
                epoch,
                status,
                retryCount,
                maxRetries,
                lastError,
                createdAt,
                publishedAt
        );
    }
}
