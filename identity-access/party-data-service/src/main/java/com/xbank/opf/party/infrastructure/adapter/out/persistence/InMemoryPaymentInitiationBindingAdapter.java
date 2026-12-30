package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * Atomic in-memory persistence adapter enforcing client-scoped idempotency resolution and single-use consent binding (OPF-131).
 */
@Repository
public class InMemoryPaymentInitiationBindingAdapter implements PaymentInitiationBindingPort {

    private final Map<String, PaymentInitiationReceipt> byClientAndKey = new HashMap<>();
    private final Map<String, PaymentInitiationReceipt> byConsentId = new HashMap<>();

    @Override
    public synchronized BindResult bindAtomically(PaymentInitiationReceipt candidate) {
        String scopedKey = scopedKey(candidate.clientId(), candidate.idempotencyKey());
        PaymentInitiationReceipt existingByKey = byClientAndKey.get(scopedKey);
        if (existingByKey != null) {
            if (existingByKey.payloadFingerprint().equals(candidate.payloadFingerprint())) {
                return new BindResult(BindStatus.IDEMPOTENT_REPLAY_MATCH, existingByKey);
            }
            return new BindResult(BindStatus.IDEMPOTENCY_PAYLOAD_CONFLICT, existingByKey);
        }

        PaymentInitiationReceipt existingByConsent = byConsentId.get(candidate.consentId());
        if (existingByConsent != null) {
            return new BindResult(BindStatus.CONSENT_ALREADY_CONSUMED, existingByConsent);
        }

        byClientAndKey.put(scopedKey, candidate);
        byConsentId.put(candidate.consentId(), candidate);
        return new BindResult(BindStatus.BOUND, candidate);
    }

    @Override
    public synchronized Optional<PaymentInitiationReceipt> findByIdempotencyKey(String clientId, String idempotencyKey) {
        return Optional.ofNullable(byClientAndKey.get(scopedKey(clientId, idempotencyKey)));
    }

    @Override
    public synchronized Optional<PaymentInitiationReceipt> findByConsentId(String consentId) {
        return Optional.ofNullable(byConsentId.get(consentId));
    }

    private static String scopedKey(String clientId, String idempotencyKey) {
        return clientId + "::" + idempotencyKey;
    }
}
