package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.QueryBioPayInstrumentUseCase;
import com.xbank.opf.party.domain.model.BioPayDraftSpecVerifier;
import com.xbank.opf.party.domain.model.BioPayException;
import com.xbank.opf.party.domain.model.BioPayException.ErrorCategory;
import com.xbank.opf.party.domain.model.BioPayInstrumentQueryResult;
import com.xbank.opf.party.domain.model.BioPayPaymentRail;
import com.xbank.opf.party.domain.port.out.BioPayCryptoPort;
import com.xbank.opf.party.domain.port.out.BioPayInstrumentQueryRepositoryPort;
import com.xbank.opf.party.domain.port.out.BioPayInstrumentQueryRepositoryPort.IdempotencyRecord;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * OPF-69: Draft contract stub service for UAE BioPay v2.2-alpha1 POST /instrument-query.
 * Enforces biometric-payments BPIP role, detached JWS signature + AES-256-GCM JWE decryption,
 * zero biometric data storage/logging, bounded idempotency, and feature kill-switch.
 */
public class BioPayInstrumentQueryStubService implements QueryBioPayInstrumentUseCase {

    public static final String REQUIRED_ROLE = "biometric-payments";
    private static final Set<BioPayPaymentRail> SUPPORTED_RAILS = Set.copyOf(EnumSet.allOf(BioPayPaymentRail.class));

    private final BioPayInstrumentQueryRepositoryPort repository;
    private final BioPayCryptoPort cryptoPort;
    private final int maxItems;
    private final boolean enabled;
    private final Clock clock;

    public BioPayInstrumentQueryStubService(
            BioPayInstrumentQueryRepositoryPort repository,
            BioPayCryptoPort cryptoPort,
            int maxItems,
            boolean enabled
    ) {
        this(repository, cryptoPort, maxItems, enabled, Clock.systemUTC());
    }

    public BioPayInstrumentQueryStubService(
            BioPayInstrumentQueryRepositoryPort repository,
            BioPayCryptoPort cryptoPort,
            int maxItems,
            boolean enabled,
            Clock clock
    ) {
        this.repository = Objects.requireNonNull(repository, "repository is required");
        this.cryptoPort = Objects.requireNonNull(cryptoPort, "cryptoPort is required");
        this.maxItems = Math.max(1, maxItems);
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public BioPayInstrumentQueryResult queryInstrument(
            String idempotencyKey,
            String bpipClientId,
            Set<String> callerRoles,
            String merchantId,
            String icpIdentityTokenJwe,
            String encryptedRequestJwe,
            String requestJwsSignature
    ) {
        if (!enabled) {
            throw new BioPayException("BIOPAY_FEATURE_DISABLED", ErrorCategory.FEATURE_DISABLED,
                    "BioPay v2.2-alpha1 draft stub is disabled via OPF_BIOPAY_DRAFT_ENABLED kill switch");
        }
        if (!hasRequiredRole(callerRoles)) {
            throw new BioPayException("BIOPAY_ROLE_FORBIDDEN", ErrorCategory.ROLE_FORBIDDEN,
                    "Caller lacks mandatory Trust Framework role: " + REQUIRED_ROLE);
        }

        String idem = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        String client = requireNonBlank(bpipClientId, "bpipClientId is required");
        String merchant = requireNonBlank(merchantId, "merchantId is required");
        String icpJwe = requireNonBlank(icpIdentityTokenJwe, "icpIdentityTokenJwe is required");
        String reqJwe = requireNonBlank(encryptedRequestJwe, "encryptedRequestJwe is required");
        String sig = requireNonBlank(requestJwsSignature, "requestJwsSignature is required");

        if (!cryptoPort.verifyDetachedSignature(icpJwe + "." + reqJwe, sig)) {
            throw new BioPayException("BIOPAY_INVALID_SIGNATURE", ErrorCategory.VALIDATION,
                    "Detached JWS request signature verification failed closed");
        }

        String icpPlaintext;
        String requestPlaintext;
        try {
            icpPlaintext = cryptoPort.decryptPayload(icpJwe);
            requestPlaintext = cryptoPort.decryptPayload(reqJwe);
        } catch (RuntimeException ex) {
            throw new BioPayException("BIOPAY_INVALID_ENCRYPTION", ErrorCategory.VALIDATION,
                    "Compact AES-256-GCM JWE decryption failed closed");
        }

        if (BioPayDraftSpecVerifier.containsForbiddenBiometricField(icpPlaintext)
                || BioPayDraftSpecVerifier.containsForbiddenBiometricField(requestPlaintext)) {
            throw new BioPayException("BIOPAY_BIOMETRIC_DATA_FORBIDDEN", ErrorCategory.VALIDATION,
                    "Raw biometric data is strictly forbidden in BioPay requests, storage, and logs");
        }

        String fingerprint = client + "|" + merchant + "|" + icpJwe + "|" + reqJwe;
        Optional<IdempotencyRecord> existing = repository.findByIdempotencyKey(idem);
        if (existing.isPresent()) {
            if (!existing.get().fingerprint().equals(fingerprint)) {
                throw new BioPayException("BIOPAY_IDEMPOTENCY_CONFLICT", ErrorCategory.CONFLICT,
                        "Idempotency-Key conflict on POST /instrument-query: " + idem);
            }
            return existing.get().result();
        }
        if (repository.countQueries() >= maxItems) {
            throw new BioPayException("BIOPAY_LIMIT_EXCEEDED", ErrorCategory.LIMIT_EXCEEDED,
                    "BioPay draft query store reached OPF_BIOPAY_MAX_ITEMS limit: " + maxItems);
        }

        Instant now = clock.instant();
        String queryId = "biopay-q-" + UUID.randomUUID().toString().substring(0, 8);
        String instrumentPayloadJson = """
                {"queryId":"%s","merchantId":"%s","instrumentToken":"tok-biopay-%s","rails":["INSTANT_PAYMENTS","CBDC","NATIONAL_CARD_SCHEME"],"consentless":true,"draftStub":true}
                """.formatted(queryId, merchant, queryId).trim();
        String encryptedResponseJwe = cryptoPort.encryptPayload(instrumentPayloadJson);
        String responseJws = cryptoPort.signDetachedPayload(encryptedResponseJwe);

        BioPayInstrumentQueryResult result = new BioPayInstrumentQueryResult(
                queryId,
                client,
                merchant,
                encryptedResponseJwe,
                responseJws,
                SUPPORTED_RAILS,
                false,
                false,
                true,
                now
        );
        repository.saveIdempotency(new IdempotencyRecord(idem, fingerprint, result));
        return result;
    }

    private static boolean hasRequiredRole(Set<String> callerRoles) {
        if (callerRoles == null || callerRoles.isEmpty()) {
            return false;
        }
        for (String role : callerRoles) {
            if (role != null && REQUIRED_ROLE.equals(role.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BioPayException("INVALID_BIOPAY_REQUEST", ErrorCategory.VALIDATION, message);
        }
        return value.trim();
    }
}
