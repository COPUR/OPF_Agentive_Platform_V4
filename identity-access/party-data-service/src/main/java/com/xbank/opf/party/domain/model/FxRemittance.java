package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public record FxRemittance(
        String remittanceId,
        String consentId,
        String idempotencyKey,
        String onboardingId,
        String quoteId,
        String corridor,
        String sourceCurrency,
        String targetCurrency,
        BigDecimal sourceAmount,
        BigDecimal targetAmount,
        String purposeCode,
        boolean hitlRequired,
        String hitlApprovedBy,
        String nebrasReceiptId,
        FxRemittanceStatus status,
        String requestFingerprint,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public FxRemittance {
        remittanceId = requireNonBlank(remittanceId, "remittanceId");
        consentId = requireNonBlank(consentId, "consentId");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        onboardingId = requireNonBlank(onboardingId, "onboardingId");
        quoteId = requireNonBlank(quoteId, "quoteId");
        corridor = requireNonBlank(corridor, "corridor").toUpperCase(Locale.ROOT);
        sourceCurrency = requireNonBlank(sourceCurrency, "sourceCurrency").toUpperCase(Locale.ROOT);
        targetCurrency = requireNonBlank(targetCurrency, "targetCurrency").toUpperCase(Locale.ROOT);
        if (sourceAmount == null || sourceAmount.signum() <= 0 || targetAmount == null || targetAmount.signum() <= 0) {
            throw new IllegalArgumentException("Remittance amounts must be positive");
        }
        purposeCode = requireNonBlank(purposeCode, "purposeCode").toUpperCase(Locale.ROOT);
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        requestFingerprint = requireNonBlank(requestFingerprint, "requestFingerprint");
        if (createdAt == null || updatedAt == null) {
            throw new IllegalArgumentException("Remittance timestamps are required");
        }
    }

    public static FxRemittance initiate(
            String remittanceId,
            String consentId,
            String idempotencyKey,
            FxBeneficiaryOnboarding onboarding,
            FxQuote quote,
            String purposeCode,
            boolean hitlRequired,
            String fingerprint,
            Instant now
    ) {
        FxRemittanceStatus status = hitlRequired ? FxRemittanceStatus.AWAITING_HITL : FxRemittanceStatus.SETTLED;
        String receipt = hitlRequired ? null : "nebras-fx-" + UUID.randomUUID();
        return new FxRemittance(
                remittanceId,
                consentId,
                idempotencyKey,
                onboarding.onboardingId(),
                quote.quoteId(),
                quote.corridor(),
                quote.sourceCurrency(),
                quote.targetCurrency(),
                quote.sourceAmount(),
                quote.targetAmount(),
                purposeCode,
                hitlRequired,
                null,
                receipt,
                status,
                fingerprint,
                1L,
                now,
                now
        );
    }

    public static String computeRequestFingerprint(String onboardingId, String quoteId, String purposeCode) {
        String o = requireNonBlank(onboardingId, "onboardingId");
        String q = requireNonBlank(quoteId, "quoteId");
        String p = requireNonBlank(purposeCode, "purposeCode").toUpperCase(Locale.ROOT);
        return sha256Hex(o + "|" + q + "|" + p);
    }

    public FxRemittance approveHitl(String operatorSubject, Instant now) {
        String operator = requireNonBlank(operatorSubject, "hitlApprovedBy");
        if (status != FxRemittanceStatus.AWAITING_HITL) {
            throw new FxStateConflictException(
                    "FX HITL approval requires AWAITING_HITL state (current=" + status + "): " + remittanceId);
        }
        return new FxRemittance(
                remittanceId,
                consentId,
                idempotencyKey,
                onboardingId,
                quoteId,
                corridor,
                sourceCurrency,
                targetCurrency,
                sourceAmount,
                targetAmount,
                purposeCode,
                hitlRequired,
                operator,
                "nebras-fx-" + UUID.randomUUID(),
                FxRemittanceStatus.SETTLED,
                requestFingerprint,
                version + 1,
                createdAt,
                now
        );
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String sha256Hex(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
