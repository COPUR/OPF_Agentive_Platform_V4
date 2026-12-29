package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import java.util.List;

/**
 * Outbound port for recording compliance audit trail events for payment consent binding and replay protection.
 */
public interface PaymentConsentBindingAuditPort {

    PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord record);

    List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId);

    List<PaymentConsentBindingAuditRecord> findAll();
}
