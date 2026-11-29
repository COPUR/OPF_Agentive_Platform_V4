package com.xbank.opf.mediator;

import com.xbank.opf.mediator.application.service.AgentWorkflowService;
import com.xbank.opf.mediator.application.service.PaymentCommandService;
import com.xbank.opf.mediator.domain.model.DuplicatePaymentCommandException;
import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.model.OutboxEventStatus;
import com.xbank.opf.mediator.domain.model.PaymentCommand;
import com.xbank.opf.mediator.domain.model.PaymentCommandStatus;
import com.xbank.opf.mediator.domain.port.in.PersistPaymentCommandUseCase.SubmitPaymentCommand;
import com.xbank.opf.mediator.domain.port.out.OutboxPublisherPort;
import com.xbank.opf.mediator.infrastructure.adapter.in.kafka.AgentWorkflowOrchestrator;
import com.xbank.opf.mediator.infrastructure.adapter.out.InMemoryOutboxEventRepositoryAdapter;
import com.xbank.opf.mediator.infrastructure.adapter.out.InMemoryPaymentCommandRepositoryAdapter;
import com.xbank.opf.mediator.infrastructure.adapter.out.LoggingOutboxPublisherAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediatorOutboxTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T10:00:00Z");

    private InMemoryPaymentCommandRepositoryAdapter commandRepo;
    private InMemoryOutboxEventRepositoryAdapter outboxRepo;
    private LoggingOutboxPublisherAdapter loggingPublisher;
    private PaymentCommandService service;

    @BeforeEach
    void setUp() {
        commandRepo = new InMemoryPaymentCommandRepositoryAdapter();
        outboxRepo = new InMemoryOutboxEventRepositoryAdapter();
        loggingPublisher = new LoggingOutboxPublisherAdapter();
        service = new PaymentCommandService(
                commandRepo,
                outboxRepo,
                loggingPublisher,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC),
                3
        );
    }

    @Test
    void persistsPaymentCommandAndAtomicPendingOutboxEventThenDispatchesToPublished() {
        SubmitPaymentCommand request = new SubmitPaymentCommand(
                "idem-key-1001",
                "ACC-SRC-01",
                "ACC-DST-02",
                new BigDecimal("1250.50"),
                "aed",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                1764410400L
        );

        PaymentCommand persisted = service.persistPaymentCommand(request);

        assertEquals(PaymentCommandStatus.RECEIVED, persisted.status());
        assertEquals("AED", persisted.currency());
        assertEquals(1, outboxRepo.findAll().size());
        OutboxEvent pendingEvent = outboxRepo.findAll().get(0);
        assertEquals(OutboxEventStatus.PENDING, pendingEvent.status());
        assertEquals(persisted.commandId(), pendingEvent.aggregateId());
        assertEquals("PAYMENT_COMMAND_CREATED", pendingEvent.eventType());
        assertTrue(pendingEvent.isDispatchable());

        int dispatched = service.dispatchPendingOutboxEvents();

        assertEquals(1, dispatched);
        assertEquals(1, loggingPublisher.publishedEvents().size());
        assertEquals(PaymentCommandStatus.PUBLISHED, commandRepo.findById(persisted.commandId()).orElseThrow().status());
        OutboxEvent publishedEvent = outboxRepo.findById(pendingEvent.eventId()).orElseThrow();
        assertEquals(OutboxEventStatus.PUBLISHED, publishedEvent.status());
        assertNotNull(publishedEvent.publishedAt());
        assertFalse(publishedEvent.isDispatchable());
        assertEquals(0, outboxRepo.findDispatchableEvents().size());
    }

    @Test
    void rejectsDuplicateIdempotencyKeyWithoutCreatingDuplicateOutboxEvent() {
        SubmitPaymentCommand request = new SubmitPaymentCommand(
                "idem-dup-01",
                "ACC-SRC-01",
                "ACC-DST-02",
                new BigDecimal("500.00"),
                "AED",
                "trace-dup",
                1764410400L
        );

        PaymentCommand first = service.persistPaymentCommand(request);

        DuplicatePaymentCommandException ex = assertThrows(
                DuplicatePaymentCommandException.class,
                () -> service.persistPaymentCommand(request)
        );

        assertEquals("idem-dup-01", ex.getIdempotencyKey());
        assertEquals(first.commandId(), ex.getExistingCommandId());
        assertEquals(1, outboxRepo.findAll().size());
    }

    @Test
    void retriesTransientFailureAndTransitionsToDeadLetteredAfterMaxRetries() {
        AtomicInteger attempts = new AtomicInteger(0);
        OutboxPublisherPort failingPublisher = event -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("Kafka broker unavailable");
        };
        PaymentCommandService retryService = new PaymentCommandService(
                commandRepo,
                outboxRepo,
                failingPublisher,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC),
                2
        );

        PaymentCommand cmd = retryService.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-dlq-01",
                "ACC-SRC-01",
                "ACC-DST-02",
                new BigDecimal("99.95"),
                "AED",
                "trace-dlq",
                1764410400L
        ));
        String eventId = outboxRepo.findAll().get(0).eventId();

        // Attempt 1 -> FAILED (still dispatchable)
        assertEquals(0, retryService.dispatchPendingOutboxEvents());
        OutboxEvent afterFirst = outboxRepo.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.FAILED, afterFirst.status());
        assertEquals(1, afterFirst.retryCount());
        assertEquals("Kafka broker unavailable", afterFirst.lastError());
        assertEquals(PaymentCommandStatus.FAILED, commandRepo.findById(cmd.commandId()).orElseThrow().status());
        assertEquals(1, outboxRepo.findDispatchableEvents().size());

        // Attempt 2 -> DEAD_LETTERED (DLQ, no longer dispatchable)
        assertEquals(0, retryService.dispatchPendingOutboxEvents());
        OutboxEvent afterSecond = outboxRepo.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.DEAD_LETTERED, afterSecond.status());
        assertEquals(2, afterSecond.retryCount());
        assertEquals(PaymentCommandStatus.DEAD_LETTERED, commandRepo.findById(cmd.commandId()).orElseThrow().status());
        assertEquals(List.of(), outboxRepo.findDispatchableEvents());
        assertEquals(2, attempts.get());
    }

    @Test
    void recoversOnRetryWhenPublisherBecomesHealthyBeforeMaxRetries() {
        AtomicInteger calls = new AtomicInteger(0);
        OutboxPublisherPort flakyPublisher = event -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("");
            }
        };
        PaymentCommandService defaultCtorService = new PaymentCommandService(commandRepo, outboxRepo, flakyPublisher);

        PaymentCommand cmd = defaultCtorService.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-flaky-01",
                "ACC-1",
                "ACC-2",
                new BigDecimal("25.00"),
                "AED",
                "trace-flaky",
                10L
        ));

        assertEquals(0, defaultCtorService.dispatchPendingOutboxEvents());
        assertEquals(PaymentCommandStatus.FAILED, commandRepo.findById(cmd.commandId()).orElseThrow().status());

        assertEquals(1, defaultCtorService.dispatchPendingOutboxEvents());
        assertEquals(PaymentCommandStatus.PUBLISHED, commandRepo.findById(cmd.commandId()).orElseThrow().status());
    }

    @Test
    void validatesDomainInvariantsAndExistingAgentWorkflowOrchestration() {
        assertThrows(IllegalArgumentException.class, () -> new PaymentCommandService(
                commandRepo, outboxRepo, loggingPublisher, Clock.systemUTC(), 0
        ));
        assertThrows(IllegalArgumentException.class, () -> service.persistPaymentCommand(new SubmitPaymentCommand(
                " ", "ACC-1", "ACC-2", new BigDecimal("10.00"), "AED", "trace", 0L
        )));
        assertThrows(IllegalArgumentException.class, () -> service.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-bad-amt", "ACC-1", "ACC-2", BigDecimal.ZERO, "AED", "trace", 0L
        )));
        assertThrows(IllegalArgumentException.class, () -> service.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-bad-ccy", "ACC-1", "ACC-2", new BigDecimal("10.00"), "DIRHAM", "trace", 0L
        )));
        assertThrows(IllegalArgumentException.class, () -> service.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-neg-epoch", "ACC-1", "ACC-2", new BigDecimal("10.00"), "AED", "trace", -1L
        )));
        assertThrows(IllegalArgumentException.class, () -> OutboxEvent.pending(
                "ev-1", "agg-1", "TYPE", "idem", "{}", "trace", -1L, 3, FIXED_NOW
        ));
        assertThrows(IllegalArgumentException.class, () -> OutboxEvent.pending(
                "ev-1", "agg-1", "TYPE", "idem", "{}", "trace", 0L, 0, FIXED_NOW
        ));
        assertThrows(IllegalArgumentException.class, () -> new OutboxEvent(
                "ev-1", "agg-1", "TYPE", "idem", "{}", "trace", 0L,
                OutboxEventStatus.PENDING, -1, 3, null, FIXED_NOW, null
        ));

        AgentWorkflowService workflowService = new AgentWorkflowService();
        String result = workflowService.executeIntentWorkflow("PAYMENT_INITIATION");
        assertTrue(result.startsWith("AGENT_WORKFLOW_INITIATED_"));
        AgentWorkflowOrchestrator orchestrator = new AgentWorkflowOrchestrator(workflowService);
        orchestrator.onWorkflowEvent("PAYMENT_INITIATION");
    }
}
