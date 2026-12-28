package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ManageVrpBillingUseCase;
import com.xbank.opf.party.domain.model.ConsentOutboxEvent;
import com.xbank.opf.party.domain.model.SpendLedger;
import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpFeatureDisabledException;
import com.xbank.opf.party.domain.model.VrpIdempotencyConflictException;
import com.xbank.opf.party.domain.model.VrpMandate;
import com.xbank.opf.party.domain.model.VrpPaymentNotFoundException;
import com.xbank.opf.party.domain.model.VrpPaymentStatus;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.domain.port.out.ConsentOutboxPort;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Orchestrates OF-J2 VRP mandate limits, allow-list HITL gating, idempotent bill payments,
 * refunds, disputes, and bounded reads.
 */
public class VrpBillingService implements ManageVrpBillingUseCase {

    private static final int DEFAULT_MAX_PAGE_SIZE = 50;
    private static final String REQUIRED_PAYMENT_SCOPE = "payments";

    private final ManageConsentUseCase manageConsentUseCase;
    private final VrpRepositoryPort vrpRepositoryPort;
    private final ConsentOutboxPort consentOutboxPort;
    private final Map<String, SpendLedger> spendLedgers = new ConcurrentHashMap<>();
    private final Clock clock;
    private final int maxPageSize;
    private final boolean vrpEnabled;

    public VrpBillingService(ManageConsentUseCase manageConsentUseCase, VrpRepositoryPort vrpRepositoryPort) {
        this(manageConsentUseCase, vrpRepositoryPort, null, DEFAULT_MAX_PAGE_SIZE, true, Clock.systemUTC());
    }

    public VrpBillingService(
            ManageConsentUseCase manageConsentUseCase,
            VrpRepositoryPort vrpRepositoryPort,
            int maxPageSize,
            boolean vrpEnabled
    ) {
        this(manageConsentUseCase, vrpRepositoryPort, null, maxPageSize, vrpEnabled, Clock.systemUTC());
    }

    VrpBillingService(
            ManageConsentUseCase manageConsentUseCase,
            VrpRepositoryPort vrpRepositoryPort,
            int maxPageSize,
            boolean vrpEnabled,
            Clock clock
    ) {
        this(manageConsentUseCase, vrpRepositoryPort, null, maxPageSize, vrpEnabled, clock);
    }

    public VrpBillingService(
            ManageConsentUseCase manageConsentUseCase,
            VrpRepositoryPort vrpRepositoryPort,
            ConsentOutboxPort consentOutboxPort,
            int maxPageSize,
            boolean vrpEnabled,
            Clock clock
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.vrpRepositoryPort = Objects.requireNonNull(vrpRepositoryPort, "vrpRepositoryPort is required");
        this.consentOutboxPort = consentOutboxPort;
        this.clock = Objects.requireNonNull(clock, "clock is required");
        if (maxPageSize < 1) {
            throw new IllegalArgumentException("maxPageSize must be >= 1");
        }
        this.maxPageSize = maxPageSize;
        this.vrpEnabled = vrpEnabled;
    }

    @Override
    public VrpMandate registerMandate(
            String consentId,
            BigDecimal maxSinglePaymentAmount,
            BigDecimal periodicLimitAmount,
            String currency,
            Set<String> creditorAllowList
    ) {
        requireFeatureEnabled();
        requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(consentId, REQUIRED_PAYMENT_SCOPE);
        if (vrpRepositoryPort.findMandateByConsentId(consentId).isPresent()) {
            throw new VrpStateConflictException("VRP mandate already exists for consent: " + consentId);
        }
        VrpMandate mandate = VrpMandate.create(
                consentId,
                maxSinglePaymentAmount,
                periodicLimitAmount,
                currency,
                creditorAllowList
        );
        return vrpRepositoryPort.saveMandate(mandate);
    }

    @Override
    public VrpMandate getMandate(String consentId) {
        requireFeatureEnabled();
        requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(consentId, REQUIRED_PAYMENT_SCOPE);
        return loadMandate(consentId);
    }

    @Override
    public VrpBillPayment submitBillPayment(
            String consentId,
            String idempotencyKey,
            String creditorId,
            String billReference,
            BigDecimal amount,
            String currency
    ) {
        requireFeatureEnabled();
        requireNonBlank(consentId, "X-Consent-ID header is required");
        requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        manageConsentUseCase.validateAuthorizedConsent(consentId, REQUIRED_PAYMENT_SCOPE);

        String normalizedKey = idempotencyKey.trim();
        String expectedFingerprint = VrpBillPayment.fingerprint(creditorId, requireNonBlank(billReference, "billReference is required"), amount, currency);
        Optional<VrpBillPayment> existing = vrpRepositoryPort.findPaymentByIdempotencyKey(consentId, normalizedKey);
        if (existing.isPresent()) {
            VrpBillPayment recorded = existing.get();
            if (!recorded.requestFingerprint().equals(expectedFingerprint)) {
                throw new VrpIdempotencyConflictException(
                        "Idempotency-Key already used with different payment payload: " + normalizedKey);
            }
            return recorded;
        }

        // Server-owned mandate caps & allow-list are loaded strictly from persisted server state.
        VrpMandate mandate = loadMandate(consentId);
        Instant now = clock.instant();
        String periodKey = YearMonth.from(now.atZone(ZoneOffset.UTC)).toString();
        SpendLedger currentLedger = spendLedgers.computeIfAbsent(
                consentId,
                id -> SpendLedger.initialize(id, periodKey, mandate.periodicLimitAmount(), mandate.currency(), now));
        boolean periodRolledOver = !currentLedger.periodKey().equals(periodKey);
        if (!periodRolledOver) {
            mandate.validatePaymentWithinServerCaps(amount, currency);
        }
        SpendLedger nextLedger = currentLedger.recordSpend(amount, periodKey, currentLedger.version(), now);

        String paymentId = "vrp-pay-" + UUID.randomUUID();

        if (!mandate.isCreditorAllowed(creditorId)) {
            VrpBillPayment awaitingHitl = VrpBillPayment.createAwaitingHitl(
                    paymentId,
                    consentId,
                    normalizedKey,
                    creditorId,
                    billReference,
                    amount,
                    currency,
                    now
            );
            return vrpRepositoryPort.savePayment(awaitingHitl);
        }

        if (!periodRolledOver) {
            VrpMandate reserved = mandate.reserveSpend(amount, mandate.version());
            if (!vrpRepositoryPort.compareAndSetMandate(reserved, mandate.version())) {
                throw new VrpStateConflictException("Concurrent VRP mandate spend update detected");
            }
        }
        spendLedgers.put(consentId, nextLedger);
        VrpBillPayment settled = VrpBillPayment.createSettled(
                paymentId,
                consentId,
                normalizedKey,
                creditorId,
                billReference,
                amount,
                currency,
                now
        );
        VrpBillPayment saved = vrpRepositoryPort.savePayment(settled);
        if (consentOutboxPort != null) {
            consentOutboxPort.save(new ConsentOutboxEvent(
                    "evt-" + UUID.randomUUID(),
                    ConsentOutboxEvent.TOPIC_CONSENT_V1,
                    consentId,
                    paymentId,
                    nextLedger.periodKey(),
                    nextLedger.cumulativeSpentAmount(),
                    nextLedger.remainingBalance(),
                    nextLedger.currency(),
                    now
            ));
        }
        return saved;
    }

    @Override
    public VrpBillPayment approveNewCreditorHitl(String paymentId, String operatorId) {
        requireFeatureEnabled();
        requireNonBlank(paymentId, "paymentId is required");
        requireNonBlank(operatorId, "operatorId is required");

        VrpBillPayment currentPayment = loadPayment(paymentId);
        manageConsentUseCase.validateAuthorizedConsent(currentPayment.consentId(), REQUIRED_PAYMENT_SCOPE);
        if (currentPayment.status() != VrpPaymentStatus.AWAITING_HITL) {
            throw new VrpStateConflictException("VRP payment " + paymentId + " is not awaiting HITL approval");
        }

        VrpMandate mandate = loadMandate(currentPayment.consentId());
        VrpMandate reserved = mandate.reserveSpend(currentPayment.amount(), mandate.version());
        if (!vrpRepositoryPort.compareAndSetMandate(reserved, mandate.version())) {
            throw new VrpStateConflictException("Concurrent VRP mandate spend update detected");
        }

        VrpBillPayment approved = currentPayment.approveHitl(operatorId, clock.instant(), currentPayment.version());
        if (!vrpRepositoryPort.compareAndSetPayment(approved, currentPayment.version())) {
            VrpMandate compensated = reserved.releaseSpend(currentPayment.amount(), reserved.version());
            vrpRepositoryPort.compareAndSetMandate(compensated, reserved.version());
            throw new VrpStateConflictException("VRP payment concurrent modification detected");
        }
        return approved;
    }

    @Override
    public VrpBillPayment refundPayment(String consentId, String paymentId) {
        requireFeatureEnabled();
        requireNonBlank(consentId, "X-Consent-ID header is required");
        requireNonBlank(paymentId, "paymentId is required");
        manageConsentUseCase.validateAuthorizedConsent(consentId, REQUIRED_PAYMENT_SCOPE);

        VrpBillPayment currentPayment = loadOwnedPayment(consentId, paymentId);
        VrpBillPayment refunded = currentPayment.refund(clock.instant(), currentPayment.version());
        if (!vrpRepositoryPort.compareAndSetPayment(refunded, currentPayment.version())) {
            throw new VrpStateConflictException("VRP payment concurrent modification detected");
        }

        VrpMandate mandate = loadMandate(consentId);
        VrpMandate released = mandate.releaseSpend(currentPayment.amount(), mandate.version());
        if (!vrpRepositoryPort.compareAndSetMandate(released, mandate.version())) {
            throw new VrpStateConflictException("Concurrent VRP mandate spend update detected");
        }
        return refunded;
    }

    @Override
    public VrpBillPayment disputePayment(String consentId, String paymentId, String reason) {
        requireFeatureEnabled();
        requireNonBlank(consentId, "X-Consent-ID header is required");
        requireNonBlank(paymentId, "paymentId is required");
        manageConsentUseCase.validateAuthorizedConsent(consentId, REQUIRED_PAYMENT_SCOPE);

        VrpBillPayment currentPayment = loadOwnedPayment(consentId, paymentId);
        VrpBillPayment disputed = currentPayment.dispute(reason, clock.instant(), currentPayment.version());
        if (!vrpRepositoryPort.compareAndSetPayment(disputed, currentPayment.version())) {
            throw new VrpStateConflictException("VRP payment concurrent modification detected");
        }
        return disputed;
    }

    @Override
    public List<VrpBillPayment> listPayments(String consentId) {
        requireFeatureEnabled();
        requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(consentId, REQUIRED_PAYMENT_SCOPE);
        loadMandate(consentId);
        return vrpRepositoryPort.findPaymentsByConsent(consentId, maxPageSize);
    }

    private VrpMandate loadMandate(String consentId) {
        return vrpRepositoryPort.findMandateByConsentId(consentId)
                .orElseThrow(() -> new VrpStateConflictException("No VRP mandate registered for consent: " + consentId));
    }

    private VrpBillPayment loadPayment(String paymentId) {
        return vrpRepositoryPort.findPaymentById(paymentId)
                .orElseThrow(() -> new VrpPaymentNotFoundException(paymentId));
    }

    private VrpBillPayment loadOwnedPayment(String consentId, String paymentId) {
        VrpBillPayment payment = loadPayment(paymentId);
        if (!payment.consentId().equals(consentId)) {
            throw new VrpPaymentNotFoundException(paymentId);
        }
        return payment;
    }

    private void requireFeatureEnabled() {
        if (!vrpEnabled) {
            throw new VrpFeatureDisabledException("VRP billing flow is disabled by server configuration");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
