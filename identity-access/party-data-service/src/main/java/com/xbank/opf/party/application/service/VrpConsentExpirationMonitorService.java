package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.VrpConsentExpirationOutboxEvent;
import com.xbank.opf.party.domain.model.VrpMandate;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.VrpConsentExpirationOutboxPort;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Monitors VRP consent expiration (< 7 days remaining window) under optimistic locking,
 * computes recommended renewal limits from historical periodic spend, and writes evt.of.consent.v1.
 */
public class VrpConsentExpirationMonitorService {

    private static final long WARNING_WINDOW_DAYS = 7L;
    private static final BigDecimal RENEWAL_HEADROOM_MULTIPLIER = new BigDecimal("1.10");

    private final ConsentRepositoryPort consentRepositoryPort;
    private final VrpRepositoryPort vrpRepositoryPort;
    private final VrpConsentExpirationOutboxPort outboxPort;
    private final Clock clock;

    public VrpConsentExpirationMonitorService(
            ConsentRepositoryPort consentRepositoryPort,
            VrpRepositoryPort vrpRepositoryPort,
            VrpConsentExpirationOutboxPort outboxPort,
            Clock clock
    ) {
        this.consentRepositoryPort = Objects.requireNonNull(consentRepositoryPort, "consentRepositoryPort is required");
        this.vrpRepositoryPort = Objects.requireNonNull(vrpRepositoryPort, "vrpRepositoryPort is required");
        this.outboxPort = Objects.requireNonNull(outboxPort, "outboxPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    public Optional<VrpConsentExpirationOutboxEvent> evaluateExpiration(
            String consentId,
            List<BigDecimal> historicalPeriodicSpends,
            long expectedMandateVersion
    ) {
        Objects.requireNonNull(consentId, "consentId is required");
        Consent consent = consentRepositoryPort.findById(consentId)
                .orElseThrow(() -> new ConsentNotFoundException("Consent not found: " + consentId));

        if (consent.status() != ConsentStatus.AUTHORISED) {
            return Optional.empty();
        }

        Instant now = clock.instant();
        Duration remaining = Duration.between(now, consent.expiresAt());
        if (remaining.isNegative() || remaining.toDays() >= WARNING_WINDOW_DAYS) {
            return Optional.empty();
        }

        VrpMandate mandate = vrpRepositoryPort.findMandateByConsentId(consentId)
                .orElseThrow(() -> new VrpStateConflictException("VRP mandate not found for consent: " + consentId));

        if (mandate.version() != expectedMandateVersion) {
            throw new VrpStateConflictException("Optimistic lock mismatch on VRP mandate: " + consentId);
        }

        BigDecimal recommendedPeriodic = calculateRecommendedLimit(historicalPeriodicSpends, mandate.periodicLimitAmount());
        BigDecimal recommendedSingle = mandate.maxSinglePaymentAmount().min(recommendedPeriodic);

        VrpConsentExpirationOutboxEvent event = new VrpConsentExpirationOutboxEvent(
                "evt-exp-" + UUID.randomUUID(),
                VrpConsentExpirationOutboxEvent.TOPIC_CONSENT_V1,
                VrpConsentExpirationOutboxEvent.STATUS_CONSENT_EXPIRATION_WARNING_EMITTED,
                consentId,
                remaining.toDays(),
                recommendedPeriodic,
                recommendedSingle,
                mandate.currency(),
                mandate.version(),
                now
        );
        return Optional.of(outboxPort.save(event));
    }

    private BigDecimal calculateRecommendedLimit(List<BigDecimal> historicalSpends, BigDecimal fallbackLimit) {
        if (historicalSpends == null || historicalSpends.isEmpty()) {
            return fallbackLimit;
        }
        BigDecimal peak = historicalSpends.stream()
                .filter(Objects::nonNull)
                .max(BigDecimal::compareTo)
                .orElse(fallbackLimit);
        return peak.multiply(RENEWAL_HEADROOM_MULTIPLIER).setScale(2, RoundingMode.HALF_UP);
    }
}
