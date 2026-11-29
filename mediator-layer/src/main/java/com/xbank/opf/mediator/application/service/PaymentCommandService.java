package com.xbank.opf.mediator.application.service;

import com.xbank.opf.mediator.domain.model.DuplicatePaymentCommandException;
import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.model.OutboxEventStatus;
import com.xbank.opf.mediator.domain.model.PaymentCommand;
import com.xbank.opf.mediator.domain.model.PaymentCommandStatus;
import com.xbank.opf.mediator.domain.port.in.PersistPaymentCommandUseCase;
import com.xbank.opf.mediator.domain.port.out.OutboxEventRepositoryPort;
import com.xbank.opf.mediator.domain.port.out.OutboxPublisherPort;
import com.xbank.opf.mediator.domain.port.out.PaymentCommandRepositoryPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentCommandService implements PersistPaymentCommandUseCase {

    public static final String EVENT_TYPE_PAYMENT_COMMAND_CREATED = "PAYMENT_COMMAND_CREATED";
    public static final int DEFAULT_MAX_RETRIES = 3;

    private final PaymentCommandRepositoryPort paymentCommandRepository;
    private final OutboxEventRepositoryPort outboxEventRepository;
    private final OutboxPublisherPort outboxPublisher;
    private final Clock clock;
    private final int maxRetries;

    @Autowired
    public PaymentCommandService(
            PaymentCommandRepositoryPort paymentCommandRepository,
            OutboxEventRepositoryPort outboxEventRepository,
            OutboxPublisherPort outboxPublisher
    ) {
        this(paymentCommandRepository, outboxEventRepository, outboxPublisher, Clock.systemUTC(), DEFAULT_MAX_RETRIES);
    }

    public PaymentCommandService(
            PaymentCommandRepositoryPort paymentCommandRepository,
            OutboxEventRepositoryPort outboxEventRepository,
            OutboxPublisherPort outboxPublisher,
            Clock clock,
            int maxRetries
    ) {
        this.paymentCommandRepository = Objects.requireNonNull(paymentCommandRepository, "paymentCommandRepository is required");
        this.outboxEventRepository = Objects.requireNonNull(outboxEventRepository, "outboxEventRepository is required");
        this.outboxPublisher = Objects.requireNonNull(outboxPublisher, "outboxPublisher is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        if (maxRetries <= 0) {
            throw new IllegalArgumentException("maxRetries must be positive");
        }
        this.maxRetries = maxRetries;
    }

    @Override
    @Transactional
    public PaymentCommand persistPaymentCommand(SubmitPaymentCommand request) {
        Objects.requireNonNull(request, "SubmitPaymentCommand request is required");
        if (request.idempotencyKey() == null || request.idempotencyKey().isBlank()) {
            throw new IllegalArgumentException("idempotencyKey is required");
        }

        String normalizedKey = request.idempotencyKey().trim();
        Optional<PaymentCommand> existing = paymentCommandRepository.findByIdempotencyKey(normalizedKey);
        if (existing.isPresent()) {
            throw new DuplicatePaymentCommandException(normalizedKey, existing.get().commandId());
        }

        Instant now = Instant.now(clock);
        String commandId = "pay-cmd-" + UUID.randomUUID();
        PaymentCommand command = PaymentCommand.create(
                commandId,
                normalizedKey,
                request.sourceAccount(),
                request.targetAccount(),
                request.amount(),
                request.currency(),
                request.traceId(),
                request.epoch(),
                now
        );
        PaymentCommand persisted = paymentCommandRepository.save(command);

        String payload = buildPayload(persisted);
        OutboxEvent outboxEvent = OutboxEvent.pending(
                "outbox-" + UUID.randomUUID(),
                persisted.commandId(),
                EVENT_TYPE_PAYMENT_COMMAND_CREATED,
                persisted.idempotencyKey(),
                payload,
                persisted.traceId(),
                persisted.epoch(),
                maxRetries,
                now
        );
        outboxEventRepository.save(outboxEvent);
        return persisted;
    }

    @Override
    public int dispatchPendingOutboxEvents() {
        List<OutboxEvent> dispatchable = outboxEventRepository.findDispatchableEvents();
        int publishedCount = 0;

        for (OutboxEvent event : dispatchable) {
            Instant now = Instant.now(clock);
            try {
                outboxPublisher.publish(event);
                outboxEventRepository.save(event.markPublished(now));
                updateCommandStatus(event.aggregateId(), PaymentCommandStatus.PUBLISHED, now);
                publishedCount++;
            } catch (RuntimeException exception) {
                OutboxEvent failedEvent = event.recordFailure(exception.getMessage());
                outboxEventRepository.save(failedEvent);
                PaymentCommandStatus commandStatus = failedEvent.status() == OutboxEventStatus.DEAD_LETTERED
                        ? PaymentCommandStatus.DEAD_LETTERED
                        : PaymentCommandStatus.FAILED;
                updateCommandStatus(event.aggregateId(), commandStatus, now);
            }
        }
        return publishedCount;
    }

    private void updateCommandStatus(String commandId, PaymentCommandStatus status, Instant now) {
        paymentCommandRepository.findById(commandId)
                .map(command -> command.transitionTo(status, now))
                .ifPresent(paymentCommandRepository::save);
    }

    private static String buildPayload(PaymentCommand command) {
        return "{\"commandId\":\"" + command.commandId()
                + "\",\"idempotencyKey\":\"" + command.idempotencyKey()
                + "\",\"amount\":\"" + command.amount().toPlainString()
                + "\",\"currency\":\"" + command.currency()
                + "\",\"traceId\":\"" + command.traceId()
                + "\",\"epoch\":" + command.epoch() + "}";
    }
}
