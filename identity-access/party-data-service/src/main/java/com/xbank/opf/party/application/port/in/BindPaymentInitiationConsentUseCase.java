package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;

/**
 * Inbound use case for Open Finance payment initiation consent binding, idempotency, and replay protection (OPF-131).
 */
public interface BindPaymentInitiationConsentUseCase {

    PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request);
}
