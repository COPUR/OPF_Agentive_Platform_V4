package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.util.List;

/**
 * Inbound use case for Open Finance payment initiation consent binding, idempotency,
 * replay protection, and tamper-evident audit trail verification (OPF-131 / OPF-136).
 */
public interface BindPaymentInitiationConsentUseCase {

    PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request);

    List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId);

    List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey);

    boolean verifyAuditIntegrity();
}
