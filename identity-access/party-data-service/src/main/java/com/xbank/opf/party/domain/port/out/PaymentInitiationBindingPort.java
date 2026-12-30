package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.util.Optional;

/**
 * Outbound port providing atomic single-use consent binding and client-scoped idempotency resolution (OPF-131).
 */
public interface PaymentInitiationBindingPort {

    enum BindStatus {
        BOUND,
        IDEMPOTENT_REPLAY_MATCH,
        IDEMPOTENCY_PAYLOAD_CONFLICT,
        CONSENT_ALREADY_CONSUMED
    }

    record BindResult(BindStatus status, PaymentInitiationReceipt receipt) {
    }

    BindResult bindAtomically(PaymentInitiationReceipt candidate);

    Optional<PaymentInitiationReceipt> findByIdempotencyKey(String clientId, String idempotencyKey);

    Optional<PaymentInitiationReceipt> findByConsentId(String consentId);
}
