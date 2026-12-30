package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;

/**
 * Inbound use case for Open Finance single-use payment initiation consent binding and replay protection (OPF-87).
 */
public interface BindPaymentInitiationConsentUseCase {

    PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request);
}
