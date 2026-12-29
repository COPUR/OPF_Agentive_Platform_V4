package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe atomic single-use payment consent binding and idempotency store.
 */
@Repository
public class InMemoryPaymentInitiationBindingAdapter implements PaymentInitiationBindingPort {

    private final Map<String, PaymentInitiationReceipt> consumedByConsent = new ConcurrentHashMap<>();
    private final Map<String, PaymentInitiationReceipt> receiptsByIdempotency = new ConcurrentHashMap<>();

    @Override
    public Optional<PaymentInitiationReceipt> findByIdempotencyKey(String consentId, String idempotencyKey) {
        return Optional.ofNullable(receiptsByIdempotency.get(compositeKey(consentId, idempotencyKey)));
    }

    @Override
    public Optional<PaymentInitiationReceipt> findConsumedByConsentId(String consentId) {
        return Optional.ofNullable(consumedByConsent.get(consentId));
    }

    @Override
    public boolean bindAtomically(PaymentInitiationReceipt receipt) {
        PaymentInitiationReceipt prior = consumedByConsent.putIfAbsent(receipt.consentId(), receipt);
        if (prior != null) {
            return false;
        }
        receiptsByIdempotency.put(compositeKey(receipt.consentId(), receipt.idempotencyKey()), receipt);
        return true;
    }

    private static String compositeKey(String consentId, String idempotencyKey) {
        return consentId + "::" + idempotencyKey;
    }
}
