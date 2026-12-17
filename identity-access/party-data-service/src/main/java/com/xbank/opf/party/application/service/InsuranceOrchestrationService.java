package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ManageInsuranceUseCase;
import com.xbank.opf.party.domain.model.InsuranceFeatureDisabledException;
import com.xbank.opf.party.domain.model.InsuranceIdempotencyConflictException;
import com.xbank.opf.party.domain.model.InsuranceLfiQuote;
import com.xbank.opf.party.domain.model.InsuranceLimitExceededException;
import com.xbank.opf.party.domain.model.InsurancePolicySummary;
import com.xbank.opf.party.domain.model.InsuranceQuoteRequest;
import com.xbank.opf.party.domain.model.InsuranceRequestNotFoundException;
import com.xbank.opf.party.domain.model.InsuranceSector;
import com.xbank.opf.party.domain.model.InsuranceStateConflictException;
import com.xbank.opf.party.domain.port.out.InsurancePayloadCipherPort;
import com.xbank.opf.party.domain.port.out.InsuranceRepositoryPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates OF-J4 Insurance comparison to issuance (OF-15, OF-16, OF-21):
 * consented policy sharing with JWE-encrypted premiums, bounded multi-LFI quoting,
 * human-only quote acceptance with CAS state checks, and signed issuance webhooks.
 */
public class InsuranceOrchestrationService implements ManageInsuranceUseCase {

    private static final String REQUIRED_INSURANCE_SCOPE = "insurance";

    private final ManageConsentUseCase manageConsentUseCase;
    private final InsuranceRepositoryPort repositoryPort;
    private final InsurancePayloadCipherPort payloadCipherPort;
    private final int maxItems;
    private final boolean insuranceEnabled;
    private final Clock clock;

    public InsuranceOrchestrationService(
            ManageConsentUseCase manageConsentUseCase,
            InsuranceRepositoryPort repositoryPort,
            InsurancePayloadCipherPort payloadCipherPort,
            int maxItems,
            boolean insuranceEnabled
    ) {
        this(manageConsentUseCase, repositoryPort, payloadCipherPort, maxItems, insuranceEnabled, Clock.systemUTC());
    }

    InsuranceOrchestrationService(
            ManageConsentUseCase manageConsentUseCase,
            InsuranceRepositoryPort repositoryPort,
            InsurancePayloadCipherPort payloadCipherPort,
            int maxItems,
            boolean insuranceEnabled,
            Clock clock
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.repositoryPort = Objects.requireNonNull(repositoryPort, "repositoryPort is required");
        this.payloadCipherPort = Objects.requireNonNull(payloadCipherPort, "payloadCipherPort is required");
        if (maxItems < 1) {
            throw new IllegalArgumentException("maxItems must be >= 1");
        }
        this.maxItems = maxItems;
        this.insuranceEnabled = insuranceEnabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public List<InsurancePolicySummary> listPolicies(String consentId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_INSURANCE_SCOPE);

        Instant now = clock.instant();
        List<InsurancePolicySummary> all = List.of(
                new InsurancePolicySummary(
                        "pol-mtr-1001",
                        normalizedConsentId,
                        "cust-ins-1",
                        "LFI-SUKOON",
                        InsuranceSector.MOTOR,
                        "UAE-MTR-2026-1001",
                        "ACTIVE",
                        payloadCipherPort.encryptPremiumPayload(
                                "{\"lfiId\":\"LFI-SUKOON\",\"annualPremium\":2850.00,\"currency\":\"AED\"}"),
                        now.plus(180, ChronoUnit.DAYS)
                ),
                new InsurancePolicySummary(
                        "pol-hlt-2002",
                        normalizedConsentId,
                        "cust-ins-1",
                        "LFI-ADNIC",
                        InsuranceSector.HEALTH,
                        "UAE-HLT-2026-2002",
                        "ACTIVE",
                        payloadCipherPort.encryptPremiumPayload(
                                "{\"lfiId\":\"LFI-ADNIC\",\"annualPremium\":4920.00,\"currency\":\"AED\"}"),
                        now.plus(240, ChronoUnit.DAYS)
                )
        );
        return all.stream().limit(maxItems).toList();
    }

    @Override
    public InsuranceQuoteRequest requestQuotes(
            String consentId,
            String idempotencyKey,
            InsuranceSector sector,
            String coverageDetails,
            BigDecimal sumInsured,
            String currency,
            List<String> lfiIds
    ) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_INSURANCE_SCOPE);

        if (lfiIds == null || lfiIds.isEmpty()) {
            throw new IllegalArgumentException("lfiIds must not be empty");
        }
        if (lfiIds.size() > maxItems) {
            throw new InsuranceLimitExceededException(
                    "Requested LFI count " + lfiIds.size() + " exceeds configured cap " + maxItems);
        }

        String fingerprint = InsuranceQuoteRequest.computeRequestFingerprint(
                sector, coverageDetails, sumInsured, currency, lfiIds);
        Optional<InsuranceQuoteRequest> existing = repositoryPort.findQuoteRequestByIdempotencyKey(
                normalizedConsentId, normalizedKey);
        if (existing.isPresent()) {
            if (!existing.get().requestFingerprint().equals(fingerprint)) {
                throw new InsuranceIdempotencyConflictException(
                        "Idempotency-Key already used with a different quote payload: " + normalizedKey);
            }
            return existing.get();
        }

        Instant now = clock.instant();
        String normalizedCurrency = currency.trim().toUpperCase(Locale.ROOT);
        List<InsuranceLfiQuote> quotes = new ArrayList<>();
        for (int idx = 0; idx < lfiIds.size(); idx++) {
            String lfiId = requireNonBlank(lfiIds.get(idx), "lfiId").toUpperCase(Locale.ROOT);
            BigDecimal rateFactor = new BigDecimal("0.018").add(
                    BigDecimal.valueOf(idx).multiply(new BigDecimal("0.002")));
            BigDecimal annualPremium = sumInsured.multiply(rateFactor).setScale(2, RoundingMode.HALF_UP);
            String premiumJson = "{\"lfiId\":\"" + lfiId + "\",\"annualPremium\":" + annualPremium.toPlainString()
                    + ",\"currency\":\"" + normalizedCurrency + "\"}";
            quotes.add(new InsuranceLfiQuote(
                    "q-" + UUID.randomUUID(),
                    lfiId,
                    sector,
                    annualPremium,
                    normalizedCurrency,
                    coverageDetails.trim(),
                    payloadCipherPort.encryptPremiumPayload(premiumJson),
                    now.plus(7, ChronoUnit.DAYS)
            ));
        }

        InsuranceQuoteRequest request = InsuranceQuoteRequest.create(
                "insreq-" + UUID.randomUUID(),
                normalizedConsentId,
                normalizedKey,
                sector,
                coverageDetails,
                sumInsured,
                normalizedCurrency,
                quotes,
                fingerprint,
                now
        );
        return repositoryPort.saveQuoteRequest(request);
    }

    @Override
    public InsuranceQuoteRequest acceptQuote(String quoteRequestId, String quoteId, String humanSubject) {
        requireFeatureEnabled();
        String reqId = requireNonBlank(quoteRequestId, "quoteRequestId is required");
        InsuranceQuoteRequest req = repositoryPort.findQuoteRequestById(reqId)
                .orElseThrow(() -> new InsuranceRequestNotFoundException("Insurance quote request not found: " + reqId));
        manageConsentUseCase.validateAuthorizedConsent(req.consentId(), REQUIRED_INSURANCE_SCOPE);

        Instant now = clock.instant();
        String sig = payloadCipherPort.signWebhookPayload(reqId + "|" + quoteId + "|QUOTE_ACCEPTED");
        InsuranceQuoteRequest updated = req.acceptQuote(quoteId, humanSubject, sig, now);
        if (!repositoryPort.compareAndSetQuoteRequest(updated, req.version())) {
            throw new InsuranceStateConflictException("Concurrent modification on quote acceptance: " + reqId);
        }
        return updated;
    }

    @Override
    public InsuranceQuoteRequest recordIssuanceWebhook(
            String quoteRequestId,
            String eventId,
            String issuedPolicyNumber,
            String traceparent
    ) {
        requireFeatureEnabled();
        String reqId = requireNonBlank(quoteRequestId, "quoteRequestId is required");
        InsuranceQuoteRequest req = repositoryPort.findQuoteRequestById(reqId)
                .orElseThrow(() -> new InsuranceRequestNotFoundException("Insurance quote request not found: " + reqId));
        manageConsentUseCase.validateAuthorizedConsent(req.consentId(), REQUIRED_INSURANCE_SCOPE);

        Instant now = clock.instant();
        String sig = payloadCipherPort.signWebhookPayload(reqId + "|" + eventId + "|" + issuedPolicyNumber);
        InsuranceQuoteRequest updated = req.recordIssuance(eventId, issuedPolicyNumber, traceparent, sig, now);
        if (updated == req) {
            return req;
        }
        if (!repositoryPort.compareAndSetQuoteRequest(updated, req.version())) {
            throw new InsuranceStateConflictException("Concurrent modification on issuance webhook: " + reqId);
        }
        return updated;
    }

    @Override
    public InsuranceQuoteRequest getQuoteRequest(String consentId, String quoteRequestId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_INSURANCE_SCOPE);
        String reqId = requireNonBlank(quoteRequestId, "quoteRequestId is required");
        InsuranceQuoteRequest req = repositoryPort.findQuoteRequestById(reqId)
                .orElseThrow(() -> new InsuranceRequestNotFoundException("Insurance quote request not found: " + reqId));
        if (!req.consentId().equals(normalizedConsentId)) {
            throw new InsuranceRequestNotFoundException(
                    "Insurance quote request " + reqId + " does not belong to consent " + normalizedConsentId);
        }
        return req;
    }

    @Override
    public List<InsuranceQuoteRequest> listQuoteRequests(String consentId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_INSURANCE_SCOPE);
        return repositoryPort.findQuoteRequestsByConsent(normalizedConsentId, maxItems);
    }

    private void requireFeatureEnabled() {
        if (!insuranceEnabled) {
            throw new InsuranceFeatureDisabledException(
                    "Insurance comparison and issuance feature is disabled (OPF_INSURANCE_ENABLED=false)");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
