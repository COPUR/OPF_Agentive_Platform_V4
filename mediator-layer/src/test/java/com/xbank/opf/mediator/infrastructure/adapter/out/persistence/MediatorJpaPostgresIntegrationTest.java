package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import com.xbank.opf.mediator.application.service.PaymentCommandService;
import com.xbank.opf.mediator.domain.model.DuplicatePaymentCommandException;
import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.model.OutboxEventStatus;
import com.xbank.opf.mediator.domain.model.PaymentCommand;
import com.xbank.opf.mediator.domain.model.PaymentCommandStatus;
import com.xbank.opf.mediator.domain.port.in.PersistPaymentCommandUseCase.SubmitPaymentCommand;
import com.xbank.opf.mediator.domain.port.out.OutboxPublisherPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OPF-54 (OPF-18.6): Executable Hibernate 7 JPA schema-validation and PostgreSQL round-trip integration test.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
@Import({
        JpaPaymentCommandRepositoryAdapter.class,
        JpaOutboxEventRepositoryAdapter.class
})
@TestPropertySource(properties = {
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:db/migration/V1__mediator_payment_outbox.sql",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "opf.mediator.persistence.mode=jpa"
})
class MediatorJpaPostgresIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.11-alpine");

    @Autowired
    private JpaPaymentCommandRepositoryAdapter paymentCommandRepo;

    @Autowired
    private JpaOutboxEventRepositoryAdapter outboxEventRepo;

    @Test
    void validatesHibernate7SchemaAndRoundTripsPaymentCommandWithAtomicOutbox() {
        Instant fixedNow = Instant.parse("2026-12-12T10:00:00Z");
        AtomicInteger published = new AtomicInteger(0);
        OutboxPublisherPort publisher = event -> published.incrementAndGet();
        PaymentCommandService service = new PaymentCommandService(
                paymentCommandRepo,
                outboxEventRepo,
                publisher,
                Clock.fixed(fixedNow, ZoneOffset.UTC),
                3
        );

        PaymentCommand persisted = service.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-pg-1001",
                "AE070331234567890123456",
                "AE070339876543210987654",
                new BigDecimal("4321.95"),
                "AED",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                1764410400L
        ));

        PaymentCommand loaded = paymentCommandRepo.findById(persisted.commandId()).orElseThrow();
        assertEquals(persisted.commandId(), loaded.commandId());
        assertEquals("idem-pg-1001", loaded.idempotencyKey());
        assertEquals(0, new BigDecimal("4321.95").compareTo(loaded.amount()));
        assertEquals(PaymentCommandStatus.RECEIVED, loaded.status());
        assertTrue(paymentCommandRepo.findByIdempotencyKey("idem-pg-1001").isPresent());

        // Duplicate idempotency key fails closed without inserting a second outbox row
        assertThrows(DuplicatePaymentCommandException.class, () -> service.persistPaymentCommand(
                new SubmitPaymentCommand(
                        "idem-pg-1001",
                        "AE070331234567890123456",
                        "AE070339876543210987654",
                        new BigDecimal("4321.95"),
                        "AED",
                        "00-trace-dup",
                        1764410400L
                )
        ));

        List<OutboxEvent> dispatchable = outboxEventRepo.findDispatchableEvents();
        assertEquals(1, dispatchable.size());
        assertEquals(OutboxEventStatus.PENDING, dispatchable.get(0).status());

        int dispatched = service.dispatchPendingOutboxEvents();
        assertEquals(1, dispatched);
        assertEquals(1, published.get());
        assertEquals(PaymentCommandStatus.PUBLISHED, paymentCommandRepo.findById(persisted.commandId()).orElseThrow().status());
        OutboxEvent doneEvent = outboxEventRepo.findById(dispatchable.get(0).eventId()).orElseThrow();
        assertEquals(OutboxEventStatus.PUBLISHED, doneEvent.status());
        assertNotNull(doneEvent.publishedAt());
        assertEquals(0, outboxEventRepo.findDispatchableEvents().size());
    }

    @Test
    void persistsFailureRetriesAndDeadLetterStateAgainstPostgres() {
        Instant fixedNow = Instant.parse("2026-12-12T11:00:00Z");
        OutboxPublisherPort failingPublisher = event -> {
            throw new IllegalStateException("Broker timeout");
        };
        PaymentCommandService retryService = new PaymentCommandService(
                paymentCommandRepo,
                outboxEventRepo,
                failingPublisher,
                Clock.fixed(fixedNow, ZoneOffset.UTC),
                2
        );

        PaymentCommand cmd = retryService.persistPaymentCommand(new SubmitPaymentCommand(
                "idem-pg-dlq-01",
                "AE070331234567890123456",
                "AE070339876543210987654",
                new BigDecimal("150.25"),
                "AED",
                "00-dlq-trace-01",
                1764410500L
        ));

        // Attempt 1 -> FAILED (still dispatchable in PostgreSQL)
        assertEquals(0, retryService.dispatchPendingOutboxEvents());
        List<OutboxEvent> afterFirst = outboxEventRepo.findDispatchableEvents();
        assertEquals(1, afterFirst.size());
        assertEquals(OutboxEventStatus.FAILED, afterFirst.get(0).status());
        assertEquals(1, afterFirst.get(0).retryCount());
        assertEquals("Broker timeout", afterFirst.get(0).lastError());
        assertEquals(PaymentCommandStatus.FAILED, paymentCommandRepo.findById(cmd.commandId()).orElseThrow().status());

        // Attempt 2 -> DEAD_LETTERED (no longer dispatchable)
        assertEquals(0, retryService.dispatchPendingOutboxEvents());
        assertEquals(0, outboxEventRepo.findDispatchableEvents().size());
        assertEquals(PaymentCommandStatus.DEAD_LETTERED, paymentCommandRepo.findById(cmd.commandId()).orElseThrow().status());
    }
}
