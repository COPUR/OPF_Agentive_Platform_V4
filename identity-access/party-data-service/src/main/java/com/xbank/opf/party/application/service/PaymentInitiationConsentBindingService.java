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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Single-domain hexagonal application service enforcing Open Finance single-use payment consent binding,
 * client-scoped idempotency replay/conflict detection, and tamper-evident SHA-256 hash-chained
 * state-transition compliance auditing (OPF-131 / OPF-136).
 */
public class PaymentInitiationConsentBindingService implements BindPaymentInitiationConsentUseCase {

    private static final ConsentScope PAYMENTS_SCOPE = ConsentScope.parseRequired("payments");
    private static final String STATE_UNKNOWN = "UNKNOWN";
    private static final String STATE_AUTHORISED = ConsentStatus.AUTHORISED.name();
    private static final String STATE_CONSUMED = "CONSUMED";

    private final ConsentRepositoryPort consentRepository;
    private final PaymentInitiationBindingPort bindingPort;
    private final PaymentConsentBindingAuditPort auditPort;
    private final Clock clock;

    public PaymentInitiationConsentBindingService(
            ConsentRepositoryPort consentRepository,
            PaymentInitiationBindingPort bindingPort,
            PaymentConsentBindingAuditPort auditPort,
            Clock clock
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.bindingPort = Objects.requireNonNull(bindingPort, "bindingPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request) {
        Instant now = clock.instant();
        if (request == null) {
            throw deny(null, null, null, null, "", STATE_UNKNOWN,
                    "INVALID_PAYMENT_REQUEST", "Payment binding request is required", false, now);
        }

        String consentId = trimOrNull(request.consentId());
        String idempotencyKey = trimOrNull(request.idempotencyKey());
        String creditorAccount = trimOrNull(request.creditorAccount());
        String currency = trimOrNull(request.currency());
        String clientId = trimOrNull(request.clientId());
        String boundConsentId = trimOrNull(request.tokenBoundConsentId());
        String interactionId = trimOrNull(request.interactionId());
        String fingerprint = request.payloadFingerprint();

        if (idempotencyKey == null) {
            throw deny(consentId, null, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required for payment initiation", false, now);
        }
        if (consentId == null
                || creditorAccount == null
                || clientId == null
                || request.amount() == null
                || request.amount().compareTo(BigDecimal.ZERO) <= 0
                || currency == null
                || currency.length() != 3) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "INVALID_PAYMENT_REQUEST", "Payment initiation request is missing required fields or has invalid amount/currency", false, now);
        }
        if (boundConsentId == null || !consentId.equals(boundConsentId)) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "CONSENT_TOKEN_MISMATCH", "Access token consent_id binding does not match requested consent", false, now);
        }

        Consent consent = consentRepository.findById(consentId).orElse(null);
        if (consent == null) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "CONSENT_NOT_FOUND", "Payment consent not found: " + consentId, false, now);
        }

        Consent refreshed = consent.expireIfNeeded(now);
        if (!refreshed.equals(consent)) {
            consentRepository.save(refreshed);
        }
        String currentState = refreshed.status().name();
        if (refreshed.status() == ConsentStatus.EXPIRED) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                    "CONSENT_EXPIRED", "Payment consent has expired", false, now);
        }
        if (refreshed.status() == ConsentStatus.REVOKED) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                    "CONSENT_REVOKED", "Payment consent has been revoked", false, now);
        }
        if (refreshed.status() != ConsentStatus.AUTHORISED) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                    "CONSENT_NOT_AUTHORISED", "Payment consent is not authorised", false, now);
        }
        if (!refreshed.scope().includes(PAYMENTS_SCOPE)) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                    "CONSENT_SCOPE_INSUFFICIENT", "Consent does not grant payments initiation scope", false, now);
        }

        String auditId = "aud-pisp-" + UUID.randomUUID();
        PaymentInitiationReceipt candidate = new PaymentInitiationReceipt(
                "pay-" + UUID.randomUUID(),
                consentId,
                idempotencyKey,
                clientId,
                fingerprint,
                creditorAccount,
                request.amount(),
                currency.toUpperCase(Locale.ROOT),
                "INITIATED",
                false,
                auditId,
                0L,
                "",
                now
        );

        PaymentInitiationBindingPort.BindResult result = bindingPort.bindAtomically(candidate);
        return switch (result.status()) {
            case BOUND -> {
                PaymentConsentBindingAuditRecord entry = auditPort.append(
                        auditId, consentId, result.receipt().paymentId(), idempotencyKey, clientId, interactionId,
                        PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                        STATE_AUTHORISED, STATE_CONSUMED,
                        "PAYMENT_CONSENT_BOUND", fingerprint, now
                );
                yield result.receipt().withAuditEvidence(entry.auditId(), entry.sequence(), entry.entryHash());
            }
            case IDEMPOTENT_REPLAY_MATCH -> {
                PaymentConsentBindingAuditRecord entry = auditPort.append(
                        auditId, consentId, result.receipt().paymentId(), idempotencyKey, clientId, interactionId,
                        PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        STATE_CONSUMED, STATE_CONSUMED,
                        "IDEMPOTENT_REPLAY_RETURNED", fingerprint, now
                );
                yield result.receipt().asIdempotentReplay(entry.auditId(), entry.sequence(), entry.entryHash());
            }
            case IDEMPOTENCY_PAYLOAD_CONFLICT -> throw deny(
                    consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_CONSUMED,
                    "IDEMPOTENCY_PAYLOAD_CONFLICT",
                    "Idempotency-Key was already used with a different payment payload",
                    true,
                    now
            );
            case CONSENT_ALREADY_CONSUMED -> throw deny(
                    consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_CONSUMED,
                    "CONSENT_ALREADY_CONSUMED",
                    "Single-use payment consent has already been consumed by a prior initiation",
                    false,
                    now
            );
        };
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId) {
        return auditPort.findByConsentId(consentId);
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey) {
        return auditPort.findByIdempotencyKey(idempotencyKey);
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    private PaymentConsentBindingException deny(
            String consentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            String fingerprint,
            String preservedState,
            String reasonCode,
            String message,
            boolean conflict,
            Instant now
    ) {
        String auditId = "aud-pisp-" + UUID.randomUUID();
        PaymentConsentBindingAuditRecord entry = auditPort.append(
                auditId,
                consentId,
                null,
                idempotencyKey,
                clientId,
                interactionId,
                PaymentConsentBindingAuditRecord.Outcome.DENIED,
                preservedState,
                preservedState,
                reasonCode,
                fingerprint,
                now
        );
        return new PaymentConsentBindingException(reasonCode, message, auditId, entry.entryHash(), conflict);
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
