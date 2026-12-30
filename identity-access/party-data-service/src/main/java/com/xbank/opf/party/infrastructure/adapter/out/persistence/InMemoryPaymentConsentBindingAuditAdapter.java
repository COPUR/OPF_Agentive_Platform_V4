package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe append-only compliance audit adapter maintaining a monotonic SHA-256 hash chain
 * for Open Finance payment initiation consent binding and replay protection events (OPF-131 / OPF-136).
 */
@Repository
public class InMemoryPaymentConsentBindingAuditAdapter implements PaymentConsentBindingAuditPort {

    private final List<PaymentConsentBindingAuditRecord> chain = new ArrayList<>();

    @Override
    public synchronized PaymentConsentBindingAuditRecord append(
            String auditId,
            String consentId,
            String paymentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            PaymentConsentBindingAuditRecord.Outcome outcome,
            String fromState,
            String toState,
            String reasonCode,
            String payloadFingerprint,
            Instant recordedAt
    ) {
        long nextSeq = chain.size() + 1L;
        String previousHash = chain.isEmpty()
                ? PaymentConsentBindingAuditRecord.GENESIS_HASH
                : chain.get(chain.size() - 1).entryHash();
        PaymentConsentBindingAuditRecord entry = PaymentConsentBindingAuditRecord.create(
                nextSeq,
                auditId,
                consentId,
                paymentId,
                idempotencyKey,
                clientId,
                interactionId,
                outcome,
                fromState,
                toState,
                reasonCode,
                payloadFingerprint,
                previousHash,
                recordedAt
        );
        chain.add(entry);
        return entry;
    }

    @Override
    public synchronized PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
        Objects.requireNonNull(entry, "audit entry is required");
        chain.add(entry);
        return entry;
    }

    @Override
    public synchronized List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
        return chain.stream()
                .filter(r -> Objects.equals(consentId, r.consentId()))
                .toList();
    }

    @Override
    public synchronized List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
        return chain.stream()
                .filter(r -> Objects.equals(idempotencyKey, r.idempotencyKey()))
                .toList();
    }

    @Override
    public synchronized List<PaymentConsentBindingAuditRecord> findAll() {
        return List.copyOf(chain);
    }

    @Override
    public synchronized boolean verifyChainIntegrity() {
        String expectedPrevious = PaymentConsentBindingAuditRecord.GENESIS_HASH;
        long expectedSeq = 1L;
        for (PaymentConsentBindingAuditRecord entry : chain) {
            if (entry.sequence() != expectedSeq || !entry.verifyIntegrity(expectedPrevious)) {
                return false;
            }
            expectedPrevious = entry.entryHash();
            expectedSeq++;
        }
        return true;
    }
}
