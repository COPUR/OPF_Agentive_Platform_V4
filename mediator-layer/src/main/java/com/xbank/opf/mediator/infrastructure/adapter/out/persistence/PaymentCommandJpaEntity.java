package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import com.xbank.opf.mediator.domain.model.PaymentCommand;
import com.xbank.opf.mediator.domain.model.PaymentCommandStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@EntityListeners(ComplianceAuditEntityListener.class)
@Table(name = "mediator_payment_commands")
class PaymentCommandJpaEntity {

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Id
    @Column(name = "command_id", nullable = false, length = 128)
    private String commandId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "source_account", nullable = false, length = 64)
    private String sourceAccount;

    @Column(name = "target_account", nullable = false, length = 64)
    private String targetAccount;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "trace_id", nullable = false, length = 128)
    private String traceId;

    @Column(name = "epoch", nullable = false)
    private long epoch;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private PaymentCommandStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentCommandJpaEntity() {
    }

    static PaymentCommandJpaEntity fromDomain(PaymentCommand domain) {
        PaymentCommandJpaEntity entity = new PaymentCommandJpaEntity();
        entity.commandId = domain.commandId();
        entity.idempotencyKey = domain.idempotencyKey();
        entity.updateFromDomain(domain);
        return entity;
    }

    void updateFromDomain(PaymentCommand domain) {
        this.sourceAccount = domain.sourceAccount();
        this.targetAccount = domain.targetAccount();
        this.amount = domain.amount();
        this.currency = domain.currency();
        this.traceId = domain.traceId();
        this.epoch = domain.epoch();
        this.status = domain.status();
        this.createdAt = domain.createdAt();
        this.updatedAt = domain.updatedAt();
    }

    PaymentCommand toDomain() {
        return new PaymentCommand(
                commandId,
                idempotencyKey,
                sourceAccount,
                targetAccount,
                amount,
                currency,
                traceId,
                epoch,
                status,
                createdAt,
                updatedAt
        );
    }
}
