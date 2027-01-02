package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.model.PaymentInputValidationReport;
import java.util.List;

/**
 * Inbound use case for Open Finance payment initiation consent binding, idempotency,
 * replay protection, tamper-evident audit trail verification, operational observability,
 * and bounded input validation (OPF-131 / OPF-136 / OPF-148 / OPF-155).
 */
public interface BindPaymentInitiationConsentUseCase {

    PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request);

    List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId);

    List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey);

    boolean verifyAuditIntegrity();

    PaymentBindingObservabilitySnapshot getObservabilityDiagnostics();

    List<PaymentBindingTelemetryEvent> getRecentFailures(String consentId, int maxItems);

    PaymentInputValidationReport validatePaymentInput(PaymentInitiationBindingRequest request);
}
