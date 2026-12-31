package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageCaapOperationsUseCase;
import com.xbank.opf.party.domain.model.CaapAugmentedConsent;
import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapConsentValidationResult;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapDecryptedPiiResult;
import com.xbank.opf.party.domain.model.CaapException;
import com.xbank.opf.party.domain.model.CaapException.ErrorCategory;
import com.xbank.opf.party.domain.model.CaapOperationStatus;
import com.xbank.opf.party.domain.model.CaapRegistration;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.port.out.CaapPiiCipherPort;
import com.xbank.opf.party.domain.port.out.CaapRepositoryPort;
import com.xbank.opf.party.domain.port.out.CaapRepositoryPort.IdempotencyEntry;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * OPF-70: Ozone Connect CAAP v2.1 application service implementing single-domain BIAN state transitions,
 * fail-closed challenge expiry/failure handling, AES-256-GCM JWE PII decryption, and bounded holdings listing.
 */
public class OzoneConnectCaapService implements ManageCaapOperationsUseCase {

    private static final Set<String> ALLOWED_ASSURANCE_METHODS = Set.of("UAE_PASS", "BIOMETRIC");
    private static final Set<String> ALLOWED_CHALLENGE_CHANNELS = Set.of("UAE_PASS_PUSH", "BIOMETRIC_FIDO2");
    private static final Set<String> ALLOWED_CHALLENGE_OUTCOMES = Set.of("VERIFIED", "FAILED");
    private static final Set<String> ALLOWED_PII_PURPOSES = Set.of("IDENTITY_VERIFICATION", "CONSENT_AUGMENTATION");

    private final ConsentRepositoryPort consentRepository;
    private final CaapRepositoryPort caapRepository;
    private final CaapPiiCipherPort piiCipher;
    private final int maxItems;
    private final long challengeTtlSeconds;
    private final boolean enabled;
    private final Clock clock;

    public OzoneConnectCaapService(
            ConsentRepositoryPort consentRepository,
            CaapRepositoryPort caapRepository,
            CaapPiiCipherPort piiCipher,
            int maxItems,
            long challengeTtlSeconds,
            boolean enabled
    ) {
        this(consentRepository, caapRepository, piiCipher, maxItems, challengeTtlSeconds, enabled, Clock.systemUTC());
    }

    public OzoneConnectCaapService(
            ConsentRepositoryPort consentRepository,
            CaapRepositoryPort caapRepository,
            CaapPiiCipherPort piiCipher,
            int maxItems,
            long challengeTtlSeconds,
            boolean enabled,
            Clock clock
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.caapRepository = Objects.requireNonNull(caapRepository, "caapRepository is required");
        this.piiCipher = Objects.requireNonNull(piiCipher, "piiCipher is required");
        this.maxItems = Math.max(1, maxItems);
        this.challengeTtlSeconds = Math.max(1L, challengeTtlSeconds);
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public CaapRegistration initialiseRegistration(
            String idempotencyKey,
            String customerId,
            String lfiOrganisationId,
            String assuranceMethod
    ) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String cust = requireNonBlank(customerId, "customerId is required");
        String lfi = requireNonBlank(lfiOrganisationId, "lfiOrganisationId is required");
        String method = requireNonBlank(assuranceMethod, "assuranceMethod is required").toUpperCase(Locale.ROOT);
        if (!ALLOWED_ASSURANCE_METHODS.contains(method)) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "Unsupported CAAP assuranceMethod: " + method);
        }

        String fp = "REG_INIT|" + cust + "|" + lfi + "|" + method;
        Optional<CaapRegistration> cached = checkIdempotency(idem, "REG_INIT", fp, CaapRegistration.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        if (caapRepository.countRegistrations() >= maxItems) {
            throw new CaapException("CAAP_LIMIT_EXCEEDED", ErrorCategory.LIMIT_EXCEEDED,
                    "CAAP registration store reached OPF_CAAP_MAX_ITEMS limit: " + maxItems);
        }

        Instant now = clock.instant();
        CaapRegistration created = caapRepository.saveRegistration(new CaapRegistration(
                "caap-reg-" + UUID.randomUUID().toString().substring(0, 8),
                cust,
                lfi,
                method,
                null,
                CaapOperationStatus.INITIATED,
                null,
                now,
                now
        ));
        caapRepository.saveIdempotency(new IdempotencyEntry(idem, "REG_INIT", fp, created));
        return created;
    }

    @Override
    public CaapRegistration completeRegistration(
            String idempotencyKey,
            String registrationId,
            String assuranceReference
    ) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String regId = requireNonBlank(registrationId, "registrationId is required");
        String ref = requireNonBlank(assuranceReference, "assuranceReference is required");

        String fp = "REG_COMPLETE|" + regId + "|" + ref;
        Optional<CaapRegistration> cached = checkIdempotency(idem, "REG_COMPLETE", fp, CaapRegistration.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        CaapRegistration existing = caapRepository.findRegistrationById(regId)
                .orElseThrow(() -> new CaapException("CAAP_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "CAAP registration not found: " + regId));
        CaapRegistration active = caapRepository.saveRegistration(existing.complete(ref, clock.instant()));
        caapRepository.saveIdempotency(new IdempotencyEntry(idem, "REG_COMPLETE", fp, active));
        return active;
    }

    @Override
    public CaapRegistration deregister(String idempotencyKey, String registrationId, String reason) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String regId = requireNonBlank(registrationId, "registrationId is required");
        String cleanReason = requireNonBlank(reason, "reason is required");

        String fp = "REG_DEREGISTER|" + regId + "|" + cleanReason;
        Optional<CaapRegistration> cached = checkIdempotency(idem, "REG_DEREGISTER", fp, CaapRegistration.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        CaapRegistration existing = caapRepository.findRegistrationById(regId)
                .orElseThrow(() -> new CaapException("CAAP_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "CAAP registration not found: " + regId));
        CaapRegistration deregistered = caapRepository.saveRegistration(existing.deregister(cleanReason, clock.instant()));
        caapRepository.saveIdempotency(new IdempotencyEntry(idem, "REG_DEREGISTER", fp, deregistered));
        return deregistered;
    }

    @Override
    public CaapAugmentedConsent augmentConsent(
            String idempotencyKey,
            String consentId,
            String customerId,
            List<String> selectedAccountIds,
            List<String> selectedPolicyIds
    ) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String cid = requireNonBlank(consentId, "consentId is required");
        String cust = requireNonBlank(customerId, "customerId is required");
        List<String> accounts = selectedAccountIds == null ? List.of() : List.copyOf(selectedAccountIds);
        List<String> policies = selectedPolicyIds == null ? List.of() : List.copyOf(selectedPolicyIds);
        if (accounts.isEmpty() && policies.isEmpty()) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "At least one selectedAccountId or selectedPolicyId is required to augment consent");
        }

        String fp = "CONSENT_AUGMENT|" + cid + "|" + cust + "|" + String.join(",", accounts) + "|" + String.join(",", policies);
        Optional<CaapAugmentedConsent> cached = checkIdempotency(idem, "CONSENT_AUGMENT", fp, CaapAugmentedConsent.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Instant now = clock.instant();
        Consent consent = requireExistingConsent(cid).expireIfNeeded(now);
        if (consent.status() != ConsentStatus.AWAITING_AUTHORISATION) {
            throw new CaapException("CAAP_INVALID_CONSENT_STATE", ErrorCategory.CONFLICT,
                    "Consent must be AwaitingAuthorisation for CAAP augmentation, found " + consent.status().apiValue());
        }
        CaapRegistration activeReg = requireActiveRegistration(cust);

        CaapAugmentedConsent augmented = caapRepository.saveAugmentedConsent(new CaapAugmentedConsent(
                cid,
                cust,
                activeReg.registrationId(),
                accounts,
                policies,
                CaapOperationStatus.AUGMENTED,
                now
        ));
        caapRepository.saveIdempotency(new IdempotencyEntry(idem, "CONSENT_AUGMENT", fp, augmented));
        return augmented;
    }

    @Override
    public CaapConsentValidationResult validateConsent(String consentId, String customerId) {
        requireEnabled();
        String cid = requireNonBlank(consentId, "consentId is required");
        String cust = requireNonBlank(customerId, "customerId is required");
        Instant now = clock.instant();

        Consent consent = requireExistingConsent(cid).expireIfNeeded(now);
        requireActiveRegistration(cust);

        if (consent.status() != ConsentStatus.AUTHORISED) {
            throw new CaapException("CAAP_CONSENT_NOT_AUTHORISED", ErrorCategory.CONFLICT,
                    "Consent " + cid + " is not authorised (status=" + consent.status().apiValue() + ")");
        }
        CaapAugmentedConsent augmented = caapRepository.findAugmentedConsent(cid)
                .filter(a -> a.customerId().equals(cust))
                .orElseThrow(() -> new CaapException("CAAP_CONSENT_NOT_AUGMENTED", ErrorCategory.CONFLICT,
                        "Consent " + cid + " lacks CAAP augmentation for customer " + cust));
        CaapChallenge verifiedChallenge = caapRepository.findVerifiedChallengeByConsentId(cid)
                .orElseThrow(() -> new CaapException("CAAP_CHALLENGE_NOT_VERIFIED", ErrorCategory.CONFLICT,
                        "Consent " + cid + " has no verified CAAP user challenge"));

        return new CaapConsentValidationResult(
                cid,
                cust,
                true,
                consent.status().apiValue(),
                verifiedChallenge.challengeId(),
                augmented.selectedAccountIds(),
                augmented.selectedPolicyIds(),
                now
        );
    }

    @Override
    public CaapChallenge initialiseChallenge(
            String idempotencyKey,
            String consentId,
            String customerId,
            String challengeChannel
    ) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String cid = requireNonBlank(consentId, "consentId is required");
        String cust = requireNonBlank(customerId, "customerId is required");
        String channel = requireNonBlank(challengeChannel, "challengeChannel is required").toUpperCase(Locale.ROOT);
        if (!ALLOWED_CHALLENGE_CHANNELS.contains(channel)) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "Unsupported CAAP challengeChannel: " + channel);
        }

        String fp = "CHALLENGE_INIT|" + cid + "|" + cust + "|" + channel;
        Optional<CaapChallenge> cached = checkIdempotency(idem, "CHALLENGE_INIT", fp, CaapChallenge.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        requireActiveRegistration(cust);
        caapRepository.findAugmentedConsent(cid)
                .filter(a -> a.customerId().equals(cust))
                .orElseThrow(() -> new CaapException("CAAP_CONSENT_NOT_AUGMENTED", ErrorCategory.CONFLICT,
                        "Consent " + cid + " must be augmented before initialising a CAAP challenge"));

        Instant now = clock.instant();
        CaapChallenge challenge = caapRepository.saveChallenge(new CaapChallenge(
                "caap-ch-" + UUID.randomUUID().toString().substring(0, 8),
                cid,
                cust,
                channel,
                CaapOperationStatus.INITIATED,
                null,
                now,
                now.plusSeconds(challengeTtlSeconds),
                null
        ));
        caapRepository.saveIdempotency(new IdempotencyEntry(idem, "CHALLENGE_INIT", fp, challenge));
        return challenge;
    }

    @Override
    public CaapChallenge queryChallenge(String challengeId) {
        requireEnabled();
        String chId = requireNonBlank(challengeId, "challengeId is required");
        CaapChallenge found = caapRepository.findChallengeById(chId)
                .orElseThrow(() -> new CaapException("CAAP_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "CAAP challenge not found: " + chId));
        CaapChallenge evaluated = found.evaluateExpiry(clock.instant());
        if (evaluated != found) {
            caapRepository.saveChallenge(evaluated);
        }
        return evaluated;
    }

    @Override
    public CaapChallenge completeChallenge(
            String idempotencyKey,
            String challengeId,
            String outcome,
            String verificationAssertion
    ) {
        requireEnabled();
        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String chId = requireNonBlank(challengeId, "challengeId is required");
        String normOutcome = requireNonBlank(outcome, "outcome is required").toUpperCase(Locale.ROOT);
        if (!ALLOWED_CHALLENGE_OUTCOMES.contains(normOutcome)) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "Unsupported CAAP challenge outcome: " + normOutcome);
        }
        String assertion = verificationAssertion == null ? "" : verificationAssertion.trim();
        if ("VERIFIED".equals(normOutcome) && assertion.isEmpty()) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "verificationAssertion is required when outcome is VERIFIED");
        }

        String fp = "CHALLENGE_COMPLETE|" + chId + "|" + normOutcome + "|" + assertion;
        Optional<CaapChallenge> cached = checkIdempotency(idem, "CHALLENGE_COMPLETE", fp, CaapChallenge.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Instant now = clock.instant();
        CaapChallenge existing = caapRepository.findChallengeById(chId)
                .orElseThrow(() -> new CaapException("CAAP_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "CAAP challenge not found: " + chId))
                .evaluateExpiry(now);

        if (existing.status() == CaapOperationStatus.EXPIRED) {
            caapRepository.saveChallenge(existing);
            throw new CaapException("CAAP_CHALLENGE_EXPIRED", ErrorCategory.CONFLICT,
                    "CAAP challenge " + chId + " expired before completion; consent remains unauthorised");
        }
        if ("FAILED".equals(normOutcome) || existing.status() != CaapOperationStatus.INITIATED) {
            throw new CaapException("CAAP_CHALLENGE_FAILED", ErrorCategory.CONFLICT,
                    "CAAP challenge " + chId + " failed verification; zero consent state modified");
        }

        Consent authorised = requireExistingConsent(existing.consentId()).authorize(now);
        consentRepository.save(authorised);
        CaapChallenge verified = caapRepository.saveChallenge(existing.markVerified(assertion, now));
        caapRepository.saveIdempotency(new IdempotencyEntry(idem, "CHALLENGE_COMPLETE", fp, verified));
        return verified;
    }

    @Override
    public CaapDecryptedPiiResult decryptPii(String compactJwe, String purpose) {
        requireEnabled();
        String jwe = requireNonBlank(compactJwe, "compactJwe is required");
        String normPurpose = requireNonBlank(purpose, "purpose is required").toUpperCase(Locale.ROOT);
        if (!ALLOWED_PII_PURPOSES.contains(normPurpose)) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "Unsupported CAAP PII decryption purpose: " + normPurpose);
        }
        try {
            String plaintext = piiCipher.decryptPiiPayload(jwe);
            return new CaapDecryptedPiiResult(normPurpose, plaintext, clock.instant());
        } catch (RuntimeException ex) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION,
                    "CAAP JWE PII decryption failed closed");
        }
    }

    @Override
    public List<CaapCustomerHolding> listCustomerHoldings(String customerId, int requestedLimit) {
        requireEnabled();
        String cust = requireNonBlank(customerId, "customerId is required");
        requireActiveRegistration(cust);
        int boundedLimit = requestedLimit <= 0 ? maxItems : Math.min(requestedLimit, maxItems);
        return caapRepository.listHoldingsByCustomerId(cust, boundedLimit);
    }

    private Consent requireExistingConsent(String consentId) {
        return consentRepository.findById(consentId)
                .orElseThrow(() -> new CaapException("CAAP_NOT_FOUND", ErrorCategory.NOT_FOUND,
                        "Consent not found: " + consentId));
    }

    private CaapRegistration requireActiveRegistration(String customerId) {
        return caapRepository.findActiveRegistrationByCustomerId(customerId)
                .orElseThrow(() -> new CaapException("CAAP_REGISTRATION_INACTIVE", ErrorCategory.CONFLICT,
                        "Customer " + customerId + " has no active CAAP registration"));
    }

    private <T> Optional<T> checkIdempotency(String key, String operation, String fingerprint, Class<T> type) {
        Optional<IdempotencyEntry> found = caapRepository.findIdempotency(key);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyEntry entry = found.get();
        if (!entry.operation().equals(operation) || !entry.fingerprint().equals(fingerprint)) {
            throw new CaapException("CAAP_IDEMPOTENCY_CONFLICT", ErrorCategory.CONFLICT,
                    "Idempotency-Key conflict for key: " + key);
        }
        return Optional.of(type.cast(entry.result()));
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new CaapException("CAAP_FEATURE_DISABLED", ErrorCategory.FEATURE_DISABLED,
                    "Ozone Connect CAAP operations are disabled via OPF_CAAP_ENABLED kill switch");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new CaapException("INVALID_CAAP_REQUEST", ErrorCategory.VALIDATION, message);
        }
        return value.trim();
    }
}
