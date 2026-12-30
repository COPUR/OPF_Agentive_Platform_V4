package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import java.util.List;

/**
 * Outbound port for recording immutable Open Finance payment consent binding and idempotency audit trails (OPF-131).
 */
public interface PaymentConsentBindingAuditPort {

    PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry);

    List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId);

    List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey);
}
