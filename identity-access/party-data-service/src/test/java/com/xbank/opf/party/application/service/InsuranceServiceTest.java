package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.InsuranceFeatureDisabledException;
import com.xbank.opf.party.domain.model.InsuranceIdempotencyConflictException;
import com.xbank.opf.party.domain.model.InsuranceLimitExceededException;
import com.xbank.opf.party.domain.model.InsuranceQuoteRequest;
import com.xbank.opf.party.domain.model.InsuranceQuoteStatus;
import com.xbank.opf.party.domain.model.InsuranceRequestNotFoundException;
import com.xbank.opf.party.domain.model.InsuranceSector;
import com.xbank.opf.party.domain.model.InsuranceStateConflictException;
import com.xbank.opf.party.domain.port.out.InsuranceRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryInsuranceRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmInsurancePayloadCipherAdapter;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J4")})
class InsuranceServiceTest {

    private ConsentManagementService consentService;
    private InMemoryInsuranceRepositoryAdapter repo;
    private AesGcmInsurancePayloadCipherAdapter cipherAdapter;
    private InsuranceOrchestrationService insuranceService;
    private String authorizedConsentId;

    @BeforeEach
    void setUp() {
        consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        repo = new InMemoryInsuranceRepositoryAdapter();
        cipherAdapter = new AesGcmInsurancePayloadCipherAdapter();
        insuranceService = new InsuranceOrchestrationService(consentService, repo, cipherAdapter, 10, true);

        var consent = consentService.createConsent("insurance", Duration.ofMinutes(15));
        authorizedConsentId = consentService.authorizeConsent(consent.consentId()).consentId();
    }

    @Test
    void enforcesKillSwitchBoundedLfisJweRoundTripAndIdempotencyConflicts() {
        InsuranceOrchestrationService disabled =
                new InsuranceOrchestrationService(consentService, repo, cipherAdapter, 10, false);
        assertThatThrownBy(() -> disabled.listPolicies(authorizedConsentId))
                .isInstanceOf(InsuranceFeatureDisabledException.class);

        assertThatThrownBy(() -> new InsuranceOrchestrationService(consentService, repo, cipherAdapter, 0, true))
                .isInstanceOf(IllegalArgumentException.class);

        InsuranceOrchestrationService oneCap =
                new InsuranceOrchestrationService(consentService, repo, cipherAdapter, 1, true);
        assertThatThrownBy(() -> oneCap.requestQuotes(
                authorizedConsentId, "k-cap", InsuranceSector.MOTOR, "Comprehensive",
                new BigDecimal("50000.00"), "AED", List.of("LFI-SUKOON", "LFI-ADNIC")))
                .isInstanceOf(InsuranceLimitExceededException.class);

        InsuranceQuoteRequest req = insuranceService.requestQuotes(
                authorizedConsentId, "k-q-1", InsuranceSector.HEALTH, "Family Silver",
                new BigDecimal("250000.00"), "AED", List.of("LFI-SUKOON", "LFI-ADNIC"));
        assertThat(req.status()).isEqualTo(InsuranceQuoteStatus.QUOTED);
        assertThat(req.quotes()).hasSize(2);
        String decrypted = cipherAdapter.decryptPremiumPayload(req.quotes().get(0).premiumDataJwe());
        assertThat(decrypted).contains("annualPremium").contains("LFI-");

        assertThatThrownBy(() -> insuranceService.requestQuotes(
                authorizedConsentId, "k-q-1", InsuranceSector.TRAVEL, "Different",
                new BigDecimal("10000.00"), "AED", List.of("LFI-SUKOON")))
                .isInstanceOf(InsuranceIdempotencyConflictException.class);
    }

    @Test
    void enforcesHumanAcceptanceStateMachineCrossConsentIsolationAndCasBeforeIssuance() {
        InsuranceQuoteRequest req = insuranceService.requestQuotes(
                authorizedConsentId, "k-flow-1", InsuranceSector.PROPERTY, "Home Shield",
                new BigDecimal("900000.00"), "AED", List.of("LFI-SUKOON", "LFI-ADNIC"));

        // Cannot issue before human accepts
        assertThatThrownBy(() -> insuranceService.recordIssuanceWebhook(
                req.quoteRequestId(), "evt-premature", "POL-1", "00-12345678901234567890123456789012-1234567890123456-01"))
                .isInstanceOf(InsuranceStateConflictException.class);

        // Unknown quoteId rejected
        assertThatThrownBy(() -> insuranceService.acceptQuote(req.quoteRequestId(), "q-missing", "cust-1"))
                .isInstanceOf(InsuranceRequestNotFoundException.class);

        // Cross-consent isolation on getQuoteRequest
        String otherConsentId = consentService.authorizeConsent(
                consentService.createConsent("insurance", Duration.ofMinutes(15)).consentId()).consentId();
        assertThatThrownBy(() -> insuranceService.getQuoteRequest(otherConsentId, req.quoteRequestId()))
                .isInstanceOf(InsuranceRequestNotFoundException.class);

        // Optimistic CAS race blocks concurrent accept & issuance before state commit
        InMemoryInsuranceRepositoryAdapter realRepo = new InMemoryInsuranceRepositoryAdapter();
        InsuranceRepositoryPort racingRepo = new InsuranceRepositoryPort() {
            @Override
            public InsuranceQuoteRequest saveQuoteRequest(InsuranceQuoteRequest request) {
                return realRepo.saveQuoteRequest(request);
            }

            @Override
            public boolean compareAndSetQuoteRequest(InsuranceQuoteRequest updated, long expectedVersion) {
                realRepo.findQuoteRequestById(updated.quoteRequestId()).ifPresent(current ->
                        realRepo.saveQuoteRequest(current.bumpVersionForTest()));
                return realRepo.compareAndSetQuoteRequest(updated, expectedVersion);
            }

            @Override
            public Optional<InsuranceQuoteRequest> findQuoteRequestById(String quoteRequestId) {
                return realRepo.findQuoteRequestById(quoteRequestId);
            }

            @Override
            public Optional<InsuranceQuoteRequest> findQuoteRequestByIdempotencyKey(String cId, String key) {
                return realRepo.findQuoteRequestByIdempotencyKey(cId, key);
            }

            @Override
            public List<InsuranceQuoteRequest> findQuoteRequestsByConsent(String cId, int limit) {
                return realRepo.findQuoteRequestsByConsent(cId, limit);
            }
        };
        InsuranceOrchestrationService racingService =
                new InsuranceOrchestrationService(consentService, racingRepo, cipherAdapter, 10, true);
        InsuranceQuoteRequest racingReq = racingService.requestQuotes(
                authorizedConsentId, "k-race-1", InsuranceSector.MOTOR, "Basic",
                new BigDecimal("40000.00"), "AED", List.of("LFI-SUKOON"));

        assertThatThrownBy(() -> racingService.acceptQuote(
                racingReq.quoteRequestId(), racingReq.bestQuoteId(), "cust-1"))
                .isInstanceOf(InsuranceStateConflictException.class);

        InsuranceQuoteRequest accepted = realRepo.findQuoteRequestById(racingReq.quoteRequestId()).orElseThrow()
                .acceptQuote(racingReq.bestQuoteId(), "cust-1", "sig-test", java.time.Instant.now());
        realRepo.saveQuoteRequest(accepted);
        assertThatThrownBy(() -> racingService.recordIssuanceWebhook(
                racingReq.quoteRequestId(), "evt-race", "POL-RACE", null))
                .isInstanceOf(InsuranceStateConflictException.class);

        // Idempotent duplicate issuance webhook returns without double-appending events
        InsuranceQuoteRequest humanAccepted = insuranceService.acceptQuote(
                req.quoteRequestId(), req.bestQuoteId(), "cust-1");
        assertThat(humanAccepted.status()).isEqualTo(InsuranceQuoteStatus.QUOTE_ACCEPTED);

        InsuranceQuoteRequest issuedFirst = insuranceService.recordIssuanceWebhook(
                req.quoteRequestId(), "evt-dup-1", "POL-HOME-1", null);
        InsuranceQuoteRequest issuedReplay = insuranceService.recordIssuanceWebhook(
                req.quoteRequestId(), "evt-dup-1", "POL-HOME-1", null);
        assertThat(issuedReplay.webhookEvents()).hasSameSizeAs(issuedFirst.webhookEvents());
    }
}
