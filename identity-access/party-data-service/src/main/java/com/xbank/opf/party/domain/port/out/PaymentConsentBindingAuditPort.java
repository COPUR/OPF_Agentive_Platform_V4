package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import java.time.Instant;
import java.util.List;

/**
 * Outbound port for recording and verifying tamper-evident SHA-256 hash-chained Open Finance
 * payment consent binding and replay protection audit trails (OPF-131 / OPF-136).
 */
public interface PaymentConsentBindingAuditPort {

    PaymentConsentBindingAuditRecord append(
            String auditId,
            String consentId,
            String paymentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            PaymentConsentBindingAuditRecord.Outcome outcome,
            String fromState,
            String toState,
            String reasonCode,
            String payloadFingerprint,
            Instant recordedAt
    );

    PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry);

    List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId);

    List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey);

    List<PaymentConsentBindingAuditRecord> findAll();

    boolean verifyChainIntegrity();
}
