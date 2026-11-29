package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;
import com.xbank.opf.acl.application.port.in.ProviderPaymentResult;
import com.xbank.opf.acl.application.port.in.ProviderPaymentStatus;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclEvidenceOutcome;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderPayment;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderPaymentPort;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProviderPaymentServiceTest {

    @Test
    void submitsPaymentRecordsStructuredEvidenceAndReplaysSameIdempotencyKey() {
        AtomicInteger providerCalls = new AtomicInteger(0);
        BaaSProviderPaymentPort port = command -> {
            providerCalls.incrementAndGet();
            return new ProviderPayment(
                    command.paymentId(),
                    "baas-ref-101",
                    command.idempotencyKey(),
                    command.sourceAccountId(),
                    command.destinationIban(),
                    command.amount(),
                    command.currency(),
                    "ACCEPTED_SETTLEMENT_IN_PROCESS",
                    Instant.parse("2026-11-29T10:00:00Z")
            );
        };
        List<AclEvidenceEvent> events = new ArrayList<>();
        AclAuditPort auditPort = events::add;
        ProviderPaymentService service = new ProviderPaymentService(port, auditPort);

        ProviderPaymentCommand command = validCommand("idem-pay-1", "100.00");
        ProviderPaymentResult first = service.submitPayment(command);
        ProviderPaymentResult replay = service.submitPayment(command);

        assertEquals(ProviderPaymentStatus.SUBMITTED, first.status());
        assertNotNull(first.payment());
        assertEquals("baas-ref-101", first.payment().providerReference());
        assertEquals(AclEvidenceOutcome.PERMITTED, first.evidence().outcome());
        assertEquals(1764410400L, first.evidence().traceContext().epoch());

        assertEquals(ProviderPaymentStatus.SUBMITTED, replay.status());
        assertEquals("IDEMPOTENCY_CACHE", replay.evidence().source());
        assertEquals(1, providerCalls.get());
        assertEquals(2, events.size());
    }

    @Test
    void rejectsConflictingPayloadReusingSameIdempotencyKey() {
        BaaSProviderPaymentPort port = command -> new ProviderPayment(
                command.paymentId(),
                "baas-ref-102",
                command.idempotencyKey(),
                command.sourceAccountId(),
                command.destinationIban(),
                command.amount(),
                command.currency(),
                "ACCEPTED_SETTLEMENT_IN_PROCESS",
                Instant.parse("2026-11-29T10:00:00Z")
        );
        List<AclEvidenceEvent> events = new ArrayList<>();
        ProviderPaymentService service = new ProviderPaymentService(port, events::add);

        service.submitPayment(validCommand("idem-conflict-1", "100.00"));
        ProviderPaymentResult conflict = service.submitPayment(validCommand("idem-conflict-1", "250.00"));

        assertEquals(ProviderPaymentStatus.BUSINESS_REJECTED, conflict.status());
        assertEquals("IDEMPOTENCY_KEY_CONFLICT", conflict.errorCode());
        assertNull(conflict.payment());
        assertEquals(AclEvidenceOutcome.BUSINESS_REJECTED, conflict.evidence().outcome());
        assertEquals(2, events.size());
    }

    @Test
    void mapsBusinessAndTechnicalProviderExceptionsToTypedResultsAndAuditEvidence() {
        List<AclEvidenceEvent> events = new ArrayList<>();

        ProviderPaymentService businessFailService = new ProviderPaymentService(
                cmd -> {
                    throw new BaaSProviderBusinessException("INSUFFICIENT_FUNDS", "Insufficient funds");
                },
                events::add
        );
        ProviderPaymentResult rejected = businessFailService.submitPayment(validCommand("idem-biz", "5000.00"));
        assertEquals(ProviderPaymentStatus.BUSINESS_REJECTED, rejected.status());
        assertEquals("INSUFFICIENT_FUNDS", rejected.errorCode());
        assertEquals(AclEvidenceOutcome.BUSINESS_REJECTED, rejected.evidence().outcome());

        ProviderPaymentService techFailService = new ProviderPaymentService(
                cmd -> {
                    throw new BaaSProviderTechnicalException("BAAS_DOWN", "Provider timed out");
                },
                events::add
        );
        ProviderPaymentResult unavailable = techFailService.submitPayment(validCommand("idem-tech", "50.00"));
        assertEquals(ProviderPaymentStatus.TECHNICAL_UNAVAILABLE, unavailable.status());
        assertEquals("BAAS_DOWN", unavailable.errorCode());
        assertEquals(AclEvidenceOutcome.TECHNICAL_UNAVAILABLE, unavailable.evidence().outcome());
        assertEquals(2, events.size());
    }

    @Test
    void validatesPaymentCommandConstraints() {
        assertThrows(IllegalArgumentException.class, () -> new ProviderPaymentCommand(
                "pay-1", " ", "ACC-1", "AE070331234567890123456",
                new BigDecimal("10.00"), "AED", "c-1", "tpp-1", "int-1", "trace-1", 1L
        ));
        assertThrows(IllegalArgumentException.class, () -> new ProviderPaymentCommand(
                "pay-1", "idem-1", "ACC-1", "AE070331234567890123456",
                BigDecimal.ZERO, "AED", "c-1", "tpp-1", "int-1", "trace-1", 1L
        ));
        assertThrows(IllegalArgumentException.class, () -> new ProviderPaymentCommand(
                "pay-1", "idem-1", "ACC-1", "AE070331234567890123456",
                new BigDecimal("10.00"), "AEDX", "c-1", "tpp-1", "int-1", "trace-1", 1L
        ));
        assertThrows(IllegalArgumentException.class, () -> new ProviderPaymentCommand(
                "pay-1", "idem-1", "ACC-1", "AE070331234567890123456",
                new BigDecimal("10.00"), "AED", "c-1", "tpp-1", "int-1", "trace-1", -1L
        ));
    }

    private static ProviderPaymentCommand validCommand(String idempotencyKey, String amount) {
        return new ProviderPaymentCommand(
                "pay-001",
                idempotencyKey,
                "ACC-SRC-01",
                "AE070331234567890123456",
                new BigDecimal(amount),
                "aed",
                "consent-900",
                "tpp-nebras",
                "fapi-int-1",
                "00-trace-1",
                1764410400L
        );
    }
}
