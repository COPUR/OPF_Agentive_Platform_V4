package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable VRP bill or subscription payment aggregate with optimistic locking and HITL/refund/dispute transitions.
 */
public record VrpBillPayment(
        String paymentId,
        String consentId,
        String idempotencyKey,
        String creditorId,
        String billReference,
        BigDecimal amount,
        String currency,
        VrpPaymentStatus status,
        boolean hitlRequired,
        String hitlApprovedBy,
        String disputeReason,
        String requestFingerprint,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public VrpBillPayment {
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("paymentId is required");
        }
        if (consentId == null || consentId.isBlank()) {
            throw new IllegalArgumentException("consentId is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey is required");
        }
        creditorId = VrpMandate.normalizeCreditor(creditorId);
        if (billReference == null || billReference.isBlank()) {
            throw new IllegalArgumentException("billReference is required");
        }
        amount = VrpMandate.normalizePositiveAmount(amount, "amount");
        currency = VrpMandate.normalizeCurrency(currency);
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(requestFingerprint, "requestFingerprint is required");
        Objects.requireNonNull(createdAt, "createdAt is required");
        Objects.requireNonNull(updatedAt, "updatedAt is required");
        if (version < 0) {
            throw new IllegalArgumentException("version must be >= 0");
        }
    }

    public static String fingerprint(String creditorId, String billReference, BigDecimal amount, String currency) {
        return VrpMandate.normalizeCreditor(creditorId)
                + "|"
                + billReference.trim()
                + "|"
                + VrpMandate.normalizePositiveAmount(amount, "amount").toPlainString()
                + "|"
                + VrpMandate.normalizeCurrency(currency);
    }

    public static VrpBillPayment createSettled(
            String paymentId,
            String consentId,
            String idempotencyKey,
            String creditorId,
            String billReference,
            BigDecimal amount,
            String currency,
            Instant now
    ) {
        String normalizedRef = billReference.trim();
        return new VrpBillPayment(
                paymentId,
                consentId,
                idempotencyKey.trim(),
                creditorId,
                normalizedRef,
                amount,
                currency,
                VrpPaymentStatus.SETTLED,
                false,
                null,
                null,
                fingerprint(creditorId, normalizedRef, amount, currency),
                0L,
                now,
                now
        );
    }

    public static VrpBillPayment createAwaitingHitl(
            String paymentId,
            String consentId,
            String idempotencyKey,
            String creditorId,
            String billReference,
            BigDecimal amount,
            String currency,
            Instant now
    ) {
        String normalizedRef = billReference.trim();
        return new VrpBillPayment(
                paymentId,
                consentId,
                idempotencyKey.trim(),
                creditorId,
                normalizedRef,
                amount,
                currency,
                VrpPaymentStatus.AWAITING_HITL,
                true,
                null,
                null,
                fingerprint(creditorId, normalizedRef, amount, currency),
                0L,
                now,
                now
        );
    }

    public VrpBillPayment approveHitl(String operatorId, Instant now, long expectedVersion) {
        if (this.version != expectedVersion) {
            throw new VrpStateConflictException("VRP payment concurrent modification detected");
        }
        if (status != VrpPaymentStatus.AWAITING_HITL) {
            throw new VrpStateConflictException("VRP payment " + paymentId + " is not awaiting HITL approval");
        }
        if (operatorId == null || operatorId.isBlank()) {
            throw new IllegalArgumentException("operatorId is required");
        }
        return new VrpBillPayment(
                paymentId,
                consentId,
                idempotencyKey,
                creditorId,
                billReference,
                amount,
                currency,
                VrpPaymentStatus.SETTLED,
                true,
                operatorId.trim(),
                disputeReason,
                requestFingerprint,
                version + 1L,
                createdAt,
                now
        );
    }

    public VrpBillPayment refund(Instant now, long expectedVersion) {
        if (this.version != expectedVersion) {
            throw new VrpStateConflictException("VRP payment concurrent modification detected");
        }
        if (status != VrpPaymentStatus.SETTLED) {
            throw new VrpStateConflictException("Only SETTLED VRP payments can be refunded (status=" + status + ")");
        }
        return new VrpBillPayment(
                paymentId,
                consentId,
                idempotencyKey,
                creditorId,
                billReference,
                amount,
                currency,
                VrpPaymentStatus.REFUNDED,
                hitlRequired,
                hitlApprovedBy,
                disputeReason,
                requestFingerprint,
                version + 1L,
                createdAt,
                now
        );
    }

    public VrpBillPayment dispute(String reason, Instant now, long expectedVersion) {
        if (this.version != expectedVersion) {
            throw new VrpStateConflictException("VRP payment concurrent modification detected");
        }
        if (status != VrpPaymentStatus.SETTLED) {
            throw new VrpStateConflictException("Only SETTLED VRP payments can be disputed (status=" + status + ")");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("dispute reason is required");
        }
        return new VrpBillPayment(
                paymentId,
                consentId,
                idempotencyKey,
                creditorId,
                billReference,
                amount,
                currency,
                VrpPaymentStatus.DISPUTED,
                hitlRequired,
                hitlApprovedBy,
                reason.trim(),
                requestFingerprint,
                version + 1L,
                createdAt,
                now
        );
    }
}
