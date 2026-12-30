package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxFeatureDisabledException;
import com.xbank.opf.party.domain.model.FxIdempotencyConflictException;
import com.xbank.opf.party.domain.model.FxLimitExceededException;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.domain.model.FxRemittance;
import com.xbank.opf.party.domain.model.FxRemittanceStatus;
import com.xbank.opf.party.domain.model.FxRequestNotFoundException;
import com.xbank.opf.party.domain.model.FxStateConflictException;
import com.xbank.opf.party.domain.port.out.FxRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryFxRepositoryAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J5")})
class FxRemittanceServiceTest {

    private ConsentManagementService consentService;
    private InMemoryFxRepositoryAdapter repo;
    private FxRemittanceService fxService;
    private String authorizedConsentId;

    @BeforeEach
    void setUp() {
        consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        repo = new InMemoryFxRepositoryAdapter();
        fxService = new FxRemittanceService(
                consentService,
                repo,
                new BigDecimal("50000.00"),
                new BigDecimal("250000.00"),
                10,
                true
        );
        var consent = consentService.createConsent("fx", Duration.ofMinutes(15));
        authorizedConsentId = consentService.authorizeConsent(consent.consentId()).consentId();
    }

    @Test
    void enforcesKillSwitchAmountCapIdempotencyConflictsAndCrossConsentIsolation() {
        FxRemittanceService disabled = new FxRemittanceService(
                consentService, repo, new BigDecimal("50000.00"), new BigDecimal("250000.00"), 10, false);
        assertThatThrownBy(() -> disabled.listRemittances(authorizedConsentId))
                .isInstanceOf(FxFeatureDisabledException.class);

        assertThatThrownBy(() -> new FxRemittanceService(
                consentService, repo, new BigDecimal("50000.00"), new BigDecimal("250000.00"), 0, true))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> fxService.requestQuote(
                authorizedConsentId, "k-cap", "AED_TO_GBP", "AED", "GBP", new BigDecimal("300000.00")))
                .isInstanceOf(FxLimitExceededException.class);

        FxQuote q = fxService.requestQuote(
                authorizedConsentId, "k-q-1", "AED_TO_GBP", "AED", "GBP", new BigDecimal("10000.00"));
        assertThat(q.nebrasSpecVersion()).isEqualTo("2.2");

        assertThatThrownBy(() -> fxService.requestQuote(
                authorizedConsentId, "k-q-1", "AED_TO_EUR", "AED", "EUR", new BigDecimal("10000.00")))
                .isInstanceOf(FxIdempotencyConflictException.class);

        FxBeneficiaryOnboarding onboarded = fxService.onboardBeneficiary(
                authorizedConsentId, "AED_TO_GBP", "Maya Noor", "GB29NWBK60161331926819", "STANDARD");
        FxRemittance settled = fxService.executeRemittance(
                authorizedConsentId, "k-r-1", onboarded.onboardingId(), q.quoteId(), "EDUCATION");
        assertThat(settled.status()).isEqualTo(FxRemittanceStatus.SETTLED);

        assertThatThrownBy(() -> fxService.executeRemittance(
                authorizedConsentId, "k-r-1", onboarded.onboardingId(), q.quoteId(), "MEDICAL"))
                .isInstanceOf(FxIdempotencyConflictException.class);

        // Cross-consent isolation
        String otherConsentId = consentService.authorizeConsent(
                consentService.createConsent("fx", Duration.ofMinutes(15)).consentId()).consentId();
        assertThatThrownBy(() -> fxService.getRemittance(otherConsentId, settled.remittanceId()))
                .isInstanceOf(FxRequestNotFoundException.class);
        assertThatThrownBy(() -> fxService.executeRemittance(
                otherConsentId, "k-r-cross", onboarded.onboardingId(), q.quoteId(), "EDUCATION"))
                .isInstanceOf(FxRequestNotFoundException.class);
    }

    @Test
    void enforcesExpiredQuoteStateConflictHitlCasAndReapprovalGuards() {
        Instant t0 = Instant.parse("2026-12-17T10:00:00Z");
        Clock fixedStart = Clock.fixed(t0, ZoneOffset.UTC);
        FxRemittanceService timedService = new FxRemittanceService(
                consentService,
                repo,
                new BigDecimal("50000.00"),
                new BigDecimal("250000.00"),
                10,
                true,
                fixedStart
        );
        FxBeneficiaryOnboarding onb = timedService.onboardBeneficiary(
                authorizedConsentId, "AED_TO_USD", "Zaid Khan", "US64SVBKUS6S3300958879", "ENHANCED");
        FxQuote expiringQuote = timedService.requestQuote(
                authorizedConsentId, "k-exp-1", "AED_TO_USD", "AED", "USD", new BigDecimal("75000.00"));

        Clock afterExpiry = Clock.fixed(t0.plus(Duration.ofMinutes(30)), ZoneOffset.UTC);
        FxRemittanceService lateService = new FxRemittanceService(
                consentService,
                repo,
                new BigDecimal("50000.00"),
                new BigDecimal("250000.00"),
                10,
                true,
                afterExpiry
        );
        assertThatThrownBy(() -> lateService.executeRemittance(
                authorizedConsentId, "k-late-exec", onb.onboardingId(), expiringQuote.quoteId(), "TRADE"))
                .isInstanceOf(FxStateConflictException.class);

        // Concurrent CAS failure during HITL approval blocks premature settlement
        InMemoryFxRepositoryAdapter realRepo = new InMemoryFxRepositoryAdapter();
        FxRepositoryPort racingRepo = new FxRepositoryPort() {
            @Override
            public FxBeneficiaryOnboarding saveOnboarding(FxBeneficiaryOnboarding onboarding) {
                return realRepo.saveOnboarding(onboarding);
            }

            @Override
            public Optional<FxBeneficiaryOnboarding> findOnboardingById(String onboardingId) {
                return realRepo.findOnboardingById(onboardingId);
            }

            @Override
            public FxQuote saveQuote(FxQuote quote) {
                return realRepo.saveQuote(quote);
            }

            @Override
            public Optional<FxQuote> findQuoteById(String quoteId) {
                return realRepo.findQuoteById(quoteId);
            }

            @Override
            public Optional<FxQuote> findQuoteByIdempotencyKey(String cId, String key) {
                return realRepo.findQuoteByIdempotencyKey(cId, key);
            }

            @Override
            public FxRemittance saveRemittance(FxRemittance remittance) {
                return realRepo.saveRemittance(remittance);
            }

            @Override
            public boolean compareAndSetRemittance(FxRemittance updated, long expectedVersion) {
                realRepo.findRemittanceById(updated.remittanceId()).ifPresent(current ->
                        realRepo.saveRemittance(new FxRemittance(
                                current.remittanceId(), current.consentId(), current.idempotencyKey(),
                                current.onboardingId(), current.quoteId(), current.corridor(),
                                current.sourceCurrency(), current.targetCurrency(), current.sourceAmount(),
                                current.targetAmount(), current.purposeCode(), current.hitlRequired(),
                                current.hitlApprovedBy(), current.nebrasReceiptId(), current.status(),
                                current.requestFingerprint(), current.version() + 99,
                                current.createdAt(), current.updatedAt())));
                return realRepo.compareAndSetRemittance(updated, expectedVersion);
            }

            @Override
            public Optional<FxRemittance> findRemittanceById(String remittanceId) {
                return realRepo.findRemittanceById(remittanceId);
            }

            @Override
            public Optional<FxRemittance> findRemittanceByIdempotencyKey(String cId, String key) {
                return realRepo.findRemittanceByIdempotencyKey(cId, key);
            }

            @Override
            public List<FxRemittance> findRemittancesByConsent(String cId, int limit) {
                return realRepo.findRemittancesByConsent(cId, limit);
            }
        };
        FxRemittanceService racingService = new FxRemittanceService(
                consentService, racingRepo, new BigDecimal("50000.00"), new BigDecimal("250000.00"), 10, true);
        FxBeneficiaryOnboarding raceOnb = racingService.onboardBeneficiary(
                authorizedConsentId, "AED_TO_USD", "Nadia", "US64SVBKUS6S3300958879", "ENHANCED");
        FxQuote raceQuote = racingService.requestQuote(
                authorizedConsentId, "k-rq-1", "AED_TO_USD", "AED", "USD", new BigDecimal("80000.00"));
        FxRemittance pendingHitl = racingService.executeRemittance(
                authorizedConsentId, "k-rr-1", raceOnb.onboardingId(), raceQuote.quoteId(), "TRADE");
        assertThat(pendingHitl.status()).isEqualTo(FxRemittanceStatus.AWAITING_HITL);

        assertThatThrownBy(() -> racingService.approveRemittanceHitl(pendingHitl.remittanceId(), "ops-1"))
                .isInstanceOf(FxStateConflictException.class);
    }
}
