package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpMandate;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryVrpRepositoryAdapter implements VrpRepositoryPort {

    private final ConcurrentMap<String, VrpMandate> mandates = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, VrpBillPayment> payments = new ConcurrentHashMap<>();

    @Override
    public VrpMandate saveMandate(VrpMandate mandate) {
        mandates.put(mandate.consentId(), mandate);
        return mandate;
    }

    @Override
    public boolean compareAndSetMandate(VrpMandate updated, long expectedVersion) {
        VrpMandate existing = mandates.get(updated.consentId());
        if (existing == null || existing.version() != expectedVersion) {
            return false;
        }
        return mandates.replace(updated.consentId(), existing, updated);
    }

    @Override
    public Optional<VrpMandate> findMandateByConsentId(String consentId) {
        return Optional.ofNullable(mandates.get(consentId));
    }

    @Override
    public VrpBillPayment savePayment(VrpBillPayment payment) {
        payments.put(payment.paymentId(), payment);
        return payment;
    }

    @Override
    public boolean compareAndSetPayment(VrpBillPayment updated, long expectedVersion) {
        VrpBillPayment existing = payments.get(updated.paymentId());
        if (existing == null || existing.version() != expectedVersion) {
            return false;
        }
        return payments.replace(updated.paymentId(), existing, updated);
    }

    @Override
    public Optional<VrpBillPayment> findPaymentById(String paymentId) {
        return Optional.ofNullable(payments.get(paymentId));
    }

    @Override
    public Optional<VrpBillPayment> findPaymentByIdempotencyKey(String consentId, String idempotencyKey) {
        return payments.values().stream()
                .filter(p -> p.consentId().equals(consentId) && p.idempotencyKey().equals(idempotencyKey))
                .findFirst();
    }

    @Override
    public List<VrpBillPayment> findPaymentsByConsent(String consentId, int limit) {
        return payments.values().stream()
                .filter(p -> p.consentId().equals(consentId))
                .sorted(Comparator.comparing(VrpBillPayment::createdAt).thenComparing(VrpBillPayment::paymentId))
                .limit(Math.max(1, limit))
                .toList();
    }

    public List<VrpBillPayment> snapshotPayments(int limit) {
        return payments.values().stream()
                .sorted(Comparator.comparing(VrpBillPayment::createdAt).thenComparing(VrpBillPayment::paymentId))
                .limit(Math.max(1, limit))
                .toList();
    }
}
