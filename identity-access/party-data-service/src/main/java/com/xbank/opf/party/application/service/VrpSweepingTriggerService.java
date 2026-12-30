package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.domain.model.VrpMandate;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.domain.model.VrpSweepingOutboxEvent;
import com.xbank.opf.party.domain.model.VrpSweepingRule;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import com.xbank.opf.party.domain.port.out.VrpSweepingOutboxPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Automated VRP sweeping payment trigger evaluating target account balance thresholds
 * against registered VRP periodic ceilings under optimistic locking and emitting evt.of.consent.v1.
 */
public class VrpSweepingTriggerService {

    private static final String REQUIRED_PAYMENT_SCOPE = "payments";

    private final ManageConsentUseCase manageConsentUseCase;
    private final VrpRepositoryPort vrpRepositoryPort;
    private final VrpSweepingOutboxPort outboxPort;
    private final Clock clock;

    public VrpSweepingTriggerService(
            ManageConsentUseCase manageConsentUseCase,
            VrpRepositoryPort vrpRepositoryPort,
            VrpSweepingOutboxPort outboxPort,
            Clock clock
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.vrpRepositoryPort = Objects.requireNonNull(vrpRepositoryPort, "vrpRepositoryPort is required");
        this.outboxPort = Objects.requireNonNull(outboxPort, "outboxPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    public Optional<VrpSweepingOutboxEvent> evaluateAndTriggerSweep(
            VrpSweepingRule rule,
            BigDecimal currentTargetBalance,
            long expectedMandateVersion
    ) {
        Objects.requireNonNull(rule, "rule is required");
        manageConsentUseCase.validateAuthorizedConsent(rule.consentId(), REQUIRED_PAYMENT_SCOPE);

        BigDecimal sweepAmount = rule.computeSweepAmount(currentTargetBalance);
        if (sweepAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return Optional.empty();
        }

        VrpMandate mandate = vrpRepositoryPort.findMandateByConsentId(rule.consentId())
                .orElseThrow(() -> new VrpStateConflictException("VRP mandate not found for consent: " + rule.consentId()));

        if (mandate.version() != expectedMandateVersion) {
            throw new VrpStateConflictException("Optimistic lock mismatch on VRP mandate: " + rule.consentId());
        }

        mandate.validatePaymentWithinServerCaps(sweepAmount, rule.currency());
        VrpMandate reserved = mandate.reserveSpend(sweepAmount, expectedMandateVersion);
        if (!vrpRepositoryPort.compareAndSetMandate(reserved, expectedMandateVersion)) {
            throw new VrpStateConflictException("Concurrent VRP mandate update detected during sweep: " + rule.consentId());
        }

        Instant now = clock.instant();
        VrpSweepingOutboxEvent event = new VrpSweepingOutboxEvent(
                "evt-sweep-" + UUID.randomUUID(),
                VrpSweepingOutboxEvent.TOPIC_CONSENT_V1,
                VrpSweepingOutboxEvent.STATUS_SWEEPING_PAYMENT_INITIATED,
                rule.consentId(),
                rule.targetAccountId(),
                sweepAmount,
                rule.currency(),
                reserved.version(),
                now
        );
        return Optional.of(outboxPort.save(event));
    }
}
