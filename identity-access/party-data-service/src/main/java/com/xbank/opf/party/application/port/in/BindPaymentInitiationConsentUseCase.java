package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.util.List;

/**
 * Inbound use case for Open Finance payment initiation consent binding, idempotency,
 * replay protection, anchored tamper-evident audit trail query/verification, and operational
 * observability (OPF-131 / OPF-136 / OPF-148 / OPF-153).
 */
public interface BindPaymentInitiationConsentUseCase {

    PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request);

    List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId);

    List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey);

    default PaymentBindingAuditPage queryAuditTrail(PaymentBindingAuditQuery query) {
        return queryAuditTrail(query, null);
    }

    PaymentBindingAuditPage queryAuditTrail(PaymentBindingAuditQuery query, String traceparent);

    default PaymentBindingAuditVerificationReport verifyAuditTrail(String consentId) {
        return verifyAuditTrail(consentId, null);
    }

    PaymentBindingAuditVerificationReport verifyAuditTrail(String consentId, String traceparent);

    default int maxAuditQueryItems() {
        return PaymentBindingAuditQuery.DEFAULT_LIMIT;
    }

    boolean verifyAuditIntegrity();

    PaymentBindingObservabilitySnapshot getObservabilityDiagnostics();

    List<PaymentBindingTelemetryEvent> getRecentFailures(String consentId, int maxItems);
}
