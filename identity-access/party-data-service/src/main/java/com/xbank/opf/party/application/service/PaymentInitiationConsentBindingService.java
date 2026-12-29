package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Enforces single-use Open Finance payment initiation consent binding, token consent matching,
 * idempotency payload fingerprinting, and fail-closed replay rejection with immutable audit trail (OPF-87).
 */
public class PaymentInitiationConsentBindingService implements BindPaymentInitiationConsentUseCase {

    private static final ConsentScope REQUIRED_PAYMENTS_SCOPE = ConsentScope.parseRequired("payments");

    private final ConsentRepositoryPort consentRepositoryPort;
    private final PaymentInitiationBindingPort bindingPort;
    private final PaymentConsentBindingAuditPort auditPort;
    private final Clock clock;

    public PaymentInitiationConsentBindingService(
            ConsentRepositoryPort consentRepositoryPort,
            PaymentInitiationBindingPort bindingPort,
            PaymentConsentBindingAuditPort auditPort,
            Clock clock
    ) {
        this.consentRepositoryPort = Objects.requireNonNull(consentRepositoryPort, "consentRepositoryPort is required");
        this.bindingPort = Objects.requireNonNull(bindingPort, "bindingPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request) {
        Instant now = clock.instant();
        if (request == null) {
            throw deny("MALFORMED_REQUEST", "Payment initiation request is required", "", "", null, null, now);
        }

        String consentId = trim(request.consentId());
        String idempotencyKey = trim(request.idempotencyKey());
        String creditorAccount = trim(request.creditorAccount());
        String currency = trim(request.currency()).toUpperCase();
        String clientId = trim(request.clientId());
        String boundConsentId = trim(request.boundConsentId());
        String interactionId = normalizeInteractionId(request.interactionId());

        if (consentId.isBlank()
                || idempotencyKey.isBlank()
                || creditorAccount.isBlank()
                || request.amount() == null
                || request.amount().compareTo(BigDecimal.ZERO) <= 0
                || currency.length() != 3) {
            throw deny("MALFORMED_REQUEST",
                    "Valid consentId, idempotencyKey, creditorAccount, positive amount, and 3-letter currency are required",
                    consentId, idempotencyKey, clientId, interactionId, now);
        }

        if (clientId.isBlank() || (!boundConsentId.isBlank() && !boundConsentId.equals(consentId))) {
            throw deny("CONSENT_TOKEN_MISMATCH",
                    "Token client identity or consent_id binding does not match target consent: " + consentId,
                    consentId, idempotencyKey, clientId, interactionId, now);
        }

        Optional<Consent> foundConsent = consentRepositoryPort.findById(consentId);
        if (foundConsent.isEmpty()) {
            throw deny("CONSENT_NOT_FOUND", "Payment consent not found: " + consentId,
                    consentId, idempotencyKey, clientId, interactionId, now);
        }

        Consent loaded = foundConsent.get();
        Consent current = loaded.expireIfNeeded(now);
        if (!current.equals(loaded)) {
            consentRepositoryPort.save(current);
        }

        if (current.status() == ConsentStatus.EXPIRED) {
            throw deny("CONSENT_EXPIRED", "Payment consent expired; re-authentication is required",
                    consentId, idempotencyKey, clientId, interactionId, now);
        }
        if (current.status() == ConsentStatus.REVOKED) {
            throw deny("CONSENT_REVOKED", "Payment consent has been revoked",
                    consentId, idempotencyKey, clientId, interactionId, now);
        }
        if (current.status() != ConsentStatus.AUTHORISED) {
            throw deny("CONSENT_NOT_AUTHORISED", "Payment consent is not authorised",
                    consentId, idempotencyKey, clientId, interactionId, now);
        }
        if (!current.scope().includes(REQUIRED_PAYMENTS_SCOPE)) {
            throw deny("CONSENT_SCOPE_INSUFFICIENT", "Consent does not include required 'payments' scope",
                    consentId, idempotencyKey, clientId, interactionId, now);
        }

        String fingerprint = request.payloadFingerprint();

        // Check idempotency key replay first
        Optional<PaymentInitiationReceipt> existingByKey = bindingPort.findByIdempotencyKey(consentId, idempotencyKey);
        if (existingByKey.isPresent()) {
            PaymentInitiationReceipt recorded = existingByKey.get();
            if (!recorded.payloadFingerprint().equals(fingerprint)) {
                throw deny("IDEMPOTENCY_PAYLOAD_MISMATCH",
                        "Idempotency-Key already used with a different payment payload",
                        consentId, idempotencyKey, clientId, interactionId, now);
            }
            String replayAuditId = "pba-" + UUID.randomUUID();
            auditPort.record(new PaymentConsentBindingAuditRecord(
                    replayAuditId,
                    PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                    "IDEMPOTENT_REPLAY",
                    consentId,
                    recorded.paymentId(),
                    idempotencyKey,
                    clientId,
                    interactionId,
                    now
            ));
            return recorded;
        }

        // Single-use consent atomic binding (prevents replay under any new idempotency key or concurrent race)
        String paymentId = "pisp-pay-" + UUID.randomUUID();
        String auditId = "pba-" + UUID.randomUUID();
        PaymentInitiationReceipt receipt = new PaymentInitiationReceipt(
                paymentId,
                consentId,
                idempotencyKey,
                fingerprint,
                creditorAccount,
                request.amount(),
                currency,
                "INITIATED",
                auditId,
                now
        );

        if (!bindingPort.bindAtomically(receipt)) {
            throw deny("CONSENT_ALREADY_CONSUMED",
                    "Single-use payment consent has already been consumed: " + consentId,
                    consentId, idempotencyKey, clientId, interactionId, now);
        }

        auditPort.record(new PaymentConsentBindingAuditRecord(
                auditId,
                PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                "GRANTED",
                consentId,
                paymentId,
                idempotencyKey,
                clientId,
                interactionId,
                now
        ));
        return receipt;
    }

    private PaymentConsentBindingException deny(
            String reasonCode,
            String message,
            String consentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            Instant now
    ) {
        String auditId = "pba-" + UUID.randomUUID();
        auditPort.record(new PaymentConsentBindingAuditRecord(
                auditId,
                PaymentConsentBindingAuditRecord.Outcome.DENIED,
                reasonCode,
                consentId,
                null,
                idempotencyKey,
                clientId,
                normalizeInteractionId(interactionId),
                now
        ));
        return new PaymentConsentBindingException(reasonCode, message, auditId);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String normalizeInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }
}
