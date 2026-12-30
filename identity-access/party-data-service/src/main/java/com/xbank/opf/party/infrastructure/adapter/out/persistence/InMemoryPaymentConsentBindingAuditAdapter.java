package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Repository;

/**
 * Append-only compliance audit adapter for Open Finance payment consent binding and idempotency events (OPF-131).
 */
@Repository
public class InMemoryPaymentConsentBindingAuditAdapter implements PaymentConsentBindingAuditPort {

    private final List<PaymentConsentBindingAuditRecord> records = new CopyOnWriteArrayList<>();

    @Override
    public PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
        Objects.requireNonNull(entry, "audit entry is required");
        records.add(entry);
        return entry;
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
        return records.stream()
                .filter(r -> Objects.equals(consentId, r.consentId()))
                .toList();
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
        return records.stream()
                .filter(r -> Objects.equals(idempotencyKey, r.idempotencyKey()))
                .toList();
    }
}
