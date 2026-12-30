package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe compliance audit trail store for payment consent binding and replay protection.
 */
@Repository
public class InMemoryPaymentConsentBindingAuditAdapter implements PaymentConsentBindingAuditPort {

    private final List<PaymentConsentBindingAuditRecord> records = new CopyOnWriteArrayList<>();

    @Override
    public PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord record) {
        records.add(record);
        return record;
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
        return records.stream()
                .filter(r -> consentId != null && consentId.equals(r.consentId()))
                .toList();
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> findAll() {
        return List.copyOf(records);
    }
}
