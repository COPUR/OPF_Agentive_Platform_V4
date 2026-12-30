package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.util.Optional;

/**
 * Outbound port for atomic single-use payment consent binding and idempotent payment receipt lookup.
 */
public interface PaymentInitiationBindingPort {

    Optional<PaymentInitiationReceipt> findByIdempotencyKey(String consentId, String idempotencyKey);

    Optional<PaymentInitiationReceipt> findConsumedByConsentId(String consentId);

    boolean bindAtomically(PaymentInitiationReceipt receipt);
}
