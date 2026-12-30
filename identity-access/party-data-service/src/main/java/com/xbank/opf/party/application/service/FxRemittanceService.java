package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ManageFxRemittanceUseCase;
import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxFeatureDisabledException;
import com.xbank.opf.party.domain.model.FxIdempotencyConflictException;
import com.xbank.opf.party.domain.model.FxLimitExceededException;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.domain.model.FxRemittance;
import com.xbank.opf.party.domain.model.FxRequestNotFoundException;
import com.xbank.opf.party.domain.model.FxStateConflictException;
import com.xbank.opf.party.domain.port.out.FxRepositoryPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates OF-J5 FX Remittance (Nebras v2.2, OF-17): corridor onboarding, guaranteed FX quotes,
 * straight-through vs above-threshold HITL remittance execution with CAS settlement, and bounded reads.
 */
public class FxRemittanceService implements ManageFxRemittanceUseCase {

    private static final String REQUIRED_FX_SCOPE = "fx";
    private static final String NEBRAS_SPEC_VERSION = "2.2";

    private final ManageConsentUseCase manageConsentUseCase;
    private final FxRepositoryPort fxRepositoryPort;
    private final BigDecimal hitlThresholdAmount;
    private final BigDecimal maxSingleAmount;
    private final int maxItems;
    private final boolean fxEnabled;
    private final Clock clock;

    public FxRemittanceService(
            ManageConsentUseCase manageConsentUseCase,
            FxRepositoryPort fxRepositoryPort,
            BigDecimal hitlThresholdAmount,
            BigDecimal maxSingleAmount,
            int maxItems,
            boolean fxEnabled
    ) {
        this(manageConsentUseCase, fxRepositoryPort, hitlThresholdAmount, maxSingleAmount,
                maxItems, fxEnabled, Clock.systemUTC());
    }

    FxRemittanceService(
            ManageConsentUseCase manageConsentUseCase,
            FxRepositoryPort fxRepositoryPort,
            BigDecimal hitlThresholdAmount,
            BigDecimal maxSingleAmount,
            int maxItems,
            boolean fxEnabled,
            Clock clock
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.fxRepositoryPort = Objects.requireNonNull(fxRepositoryPort, "fxRepositoryPort is required");
        this.hitlThresholdAmount = Objects.requireNonNull(hitlThresholdAmount, "hitlThresholdAmount is required");
        this.maxSingleAmount = Objects.requireNonNull(maxSingleAmount, "maxSingleAmount is required");
        if (hitlThresholdAmount.signum() <= 0 || maxSingleAmount.compareTo(hitlThresholdAmount) < 0) {
            throw new IllegalArgumentException("maxSingleAmount must be >= hitlThresholdAmount > 0");
        }
        if (maxItems < 1) {
            throw new IllegalArgumentException("maxItems must be >= 1");
        }
        this.maxItems = maxItems;
        this.fxEnabled = fxEnabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public FxBeneficiaryOnboarding onboardBeneficiary(
            String consentId,
            String corridor,
            String beneficiaryName,
            String beneficiaryAccount,
            String kycTier
    ) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_FX_SCOPE);

        FxBeneficiaryOnboarding onboarding = new FxBeneficiaryOnboarding(
                "fxonb-" + UUID.randomUUID(),
                normalizedConsentId,
                corridor,
                beneficiaryName,
                beneficiaryAccount,
                kycTier,
                "ONBOARDED",
                clock.instant()
        );
        return fxRepositoryPort.saveOnboarding(onboarding);
    }

    @Override
    public FxQuote requestQuote(
            String consentId,
            String idempotencyKey,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal sourceAmount
    ) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_FX_SCOPE);

        String fingerprint = FxQuote.computeRequestFingerprint(
                corridor, sourceCurrency, targetCurrency, sourceAmount);
        if (sourceAmount.compareTo(maxSingleAmount) > 0) {
            throw new FxLimitExceededException(
                    "FX quote sourceAmount " + sourceAmount + " exceeds maxSingleAmount " + maxSingleAmount);
        }

        Optional<FxQuote> existing = fxRepositoryPort.findQuoteByIdempotencyKey(normalizedConsentId, normalizedKey);
        if (existing.isPresent()) {
            if (!existing.get().requestFingerprint().equals(fingerprint)) {
                throw new FxIdempotencyConflictException(
                        "Idempotency-Key already used with a different FX quote payload: " + normalizedKey);
            }
            return existing.get();
        }

        String normTarget = targetCurrency.trim().toUpperCase(Locale.ROOT);
        BigDecimal rate = resolveIndicativeRate(normTarget);
        BigDecimal targetAmount = sourceAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal feeAmount = sourceAmount.multiply(new BigDecimal("0.0025")).setScale(2, RoundingMode.HALF_UP);
        Instant now = clock.instant();

        FxQuote quote = new FxQuote(
                "fxq-" + UUID.randomUUID(),
                normalizedConsentId,
                normalizedKey,
                corridor,
                sourceCurrency,
                normTarget,
                sourceAmount,
                rate,
                targetAmount,
                feeAmount,
                NEBRAS_SPEC_VERSION,
                "ACTIVE",
                fingerprint,
                now.plus(15, ChronoUnit.MINUTES),
                now
        );
        return fxRepositoryPort.saveQuote(quote);
    }

    @Override
    public FxRemittance executeRemittance(
            String consentId,
            String idempotencyKey,
            String onboardingId,
            String quoteId,
            String purposeCode
    ) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_FX_SCOPE);

        String fingerprint = FxRemittance.computeRequestFingerprint(onboardingId, quoteId, purposeCode);
        Optional<FxRemittance> existing = fxRepositoryPort.findRemittanceByIdempotencyKey(
                normalizedConsentId, normalizedKey);
        if (existing.isPresent()) {
            if (!existing.get().requestFingerprint().equals(fingerprint)) {
                throw new FxIdempotencyConflictException(
                        "Idempotency-Key already used with a different FX remittance payload: " + normalizedKey);
            }
            return existing.get();
        }

        String onbId = requireNonBlank(onboardingId, "onboardingId is required");
        FxBeneficiaryOnboarding onboarding = fxRepositoryPort.findOnboardingById(onbId)
                .filter(o -> o.consentId().equals(normalizedConsentId))
                .orElseThrow(() -> new FxRequestNotFoundException("FX beneficiary onboarding not found: " + onbId));

        String qId = requireNonBlank(quoteId, "quoteId is required");
        FxQuote quote = fxRepositoryPort.findQuoteById(qId)
                .filter(q -> q.consentId().equals(normalizedConsentId))
                .orElseThrow(() -> new FxRequestNotFoundException("FX quote not found: " + qId));

        Instant now = clock.instant();
        if (quote.isExpired(now)) {
            throw new FxStateConflictException("FX quote has expired: " + qId);
        }

        boolean hitlRequired = quote.sourceAmount().compareTo(hitlThresholdAmount) > 0;
        FxRemittance remittance = FxRemittance.initiate(
                "fxrem-" + UUID.randomUUID(),
                normalizedConsentId,
                normalizedKey,
                onboarding,
                quote,
                purposeCode,
                hitlRequired,
                fingerprint,
                now
        );
        return fxRepositoryPort.saveRemittance(remittance);
    }

    @Override
    public FxRemittance approveRemittanceHitl(String remittanceId, String operatorSubject) {
        requireFeatureEnabled();
        String remId = requireNonBlank(remittanceId, "remittanceId is required");
        FxRemittance current = fxRepositoryPort.findRemittanceById(remId)
                .orElseThrow(() -> new FxRequestNotFoundException("FX remittance not found: " + remId));
        manageConsentUseCase.validateAuthorizedConsent(current.consentId(), REQUIRED_FX_SCOPE);

        FxRemittance updated = current.approveHitl(operatorSubject, clock.instant());
        if (!fxRepositoryPort.compareAndSetRemittance(updated, current.version())) {
            throw new FxStateConflictException("Concurrent modification on FX HITL approval: " + remId);
        }
        return updated;
    }

    @Override
    public FxRemittance getRemittance(String consentId, String remittanceId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_FX_SCOPE);
        String remId = requireNonBlank(remittanceId, "remittanceId is required");
        FxRemittance remittance = fxRepositoryPort.findRemittanceById(remId)
                .orElseThrow(() -> new FxRequestNotFoundException("FX remittance not found: " + remId));
        if (!remittance.consentId().equals(normalizedConsentId)) {
            throw new FxRequestNotFoundException(
                    "FX remittance " + remId + " does not belong to consent " + normalizedConsentId);
        }
        return remittance;
    }

    @Override
    public List<FxRemittance> listRemittances(String consentId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_FX_SCOPE);
        return fxRepositoryPort.findRemittancesByConsent(normalizedConsentId, maxItems);
    }

    private static BigDecimal resolveIndicativeRate(String targetCurrency) {
        return switch (targetCurrency) {
            case "USD" -> new BigDecimal("0.272294");
            case "GBP" -> new BigDecimal("0.214500");
            case "EUR" -> new BigDecimal("0.251800");
            default -> new BigDecimal("0.270000");
        };
    }

    private void requireFeatureEnabled() {
        if (!fxEnabled) {
            throw new FxFeatureDisabledException("FX remittance feature is disabled (OPF_FX_ENABLED=false)");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
