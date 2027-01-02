package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentIdempotencyRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.util.List;
import java.util.Optional;

/**
 * Inbound use case for Open Finance payment initiation consent binding, client-scoped idempotency,
 * replay protection, tamper-evident audit trail verification, and operational observability (OPF-131 / OPF-136 / OPF-148 / OPF-151).
 */
public interface BindPaymentInitiationConsentUseCase {

    PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request);

    default Optional<PaymentIdempotencyRecord> getIdempotencyRecord(
            String consentId,
            String idempotencyKey,
            String clientId,
            String tokenBoundConsentId
    ) {
        return getIdempotencyRecord(consentId, idempotencyKey, clientId, tokenBoundConsentId, null, null);
    }

    Optional<PaymentIdempotencyRecord> getIdempotencyRecord(
            String consentId,
            String idempotencyKey,
            String clientId,
            String tokenBoundConsentId,
            String interactionId,
            String traceparent
    );

    List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId);

    List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey);

    boolean verifyAuditIntegrity();

    PaymentBindingObservabilitySnapshot getObservabilityDiagnostics();

    List<PaymentBindingTelemetryEvent> getRecentFailures(String consentId, int maxItems);
}
