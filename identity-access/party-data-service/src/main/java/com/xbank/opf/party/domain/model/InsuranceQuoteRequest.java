package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public record InsuranceQuoteRequest(
        String quoteRequestId,
        String consentId,
        String idempotencyKey,
        InsuranceSector sector,
        String coverageDetails,
        BigDecimal sumInsured,
        String currency,
        List<InsuranceLfiQuote> quotes,
        String bestQuoteId,
        String acceptedQuoteId,
        String acceptedBy,
        String issuedPolicyNumber,
        InsuranceQuoteStatus status,
        List<InsuranceWebhookEvent> webhookEvents,
        String requestFingerprint,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public InsuranceQuoteRequest {
        quoteRequestId = requireNonBlank(quoteRequestId, "quoteRequestId");
        consentId = requireNonBlank(consentId, "consentId");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        requirePresent(sector, "sector is required");
        coverageDetails = requireNonBlank(coverageDetails, "coverageDetails");
        requirePresent(sumInsured, "sumInsured is required");
        if (sumInsured.signum() <= 0) {
            throw new IllegalArgumentException("sumInsured must be positive");
        }
        currency = requireNonBlank(currency, "currency").toUpperCase(Locale.ROOT);
        if (currency.length() != 3) {
            throw new IllegalArgumentException("currency must be an ISO 4217 3-letter code");
        }
        requirePresent(quotes, "quotes are required");
        if (quotes.isEmpty()) {
            throw new IllegalArgumentException("quotes must not be empty");
        }
        quotes = List.copyOf(quotes);
        bestQuoteId = requireNonBlank(bestQuoteId, "bestQuoteId");
        requirePresent(status, "status is required");
        webhookEvents = webhookEvents == null ? List.of() : List.copyOf(webhookEvents);
        requestFingerprint = requireNonBlank(requestFingerprint, "requestFingerprint");
        requirePresent(createdAt, "createdAt is required");
        requirePresent(updatedAt, "updatedAt is required");
    }

    public static InsuranceQuoteRequest create(
            String quoteRequestId,
            String consentId,
            String idempotencyKey,
            InsuranceSector sector,
            String coverageDetails,
            BigDecimal sumInsured,
            String currency,
            List<InsuranceLfiQuote> quotes,
            String requestFingerprint,
            Instant now
    ) {
        String bestId = quotes.stream()
                .min(Comparator.comparing(InsuranceLfiQuote::annualPremium).thenComparing(InsuranceLfiQuote::quoteId))
                .map(InsuranceLfiQuote::quoteId)
                .orElseThrow(() -> new IllegalArgumentException("At least one LFI quote is required"));
        return new InsuranceQuoteRequest(
                quoteRequestId,
                consentId,
                idempotencyKey,
                sector,
                coverageDetails,
                sumInsured,
                currency,
                quotes,
                bestId,
                null,
                null,
                null,
                InsuranceQuoteStatus.QUOTED,
                List.of(),
                requestFingerprint,
                1L,
                now,
                now
        );
    }

    public static String computeRequestFingerprint(
            InsuranceSector sector,
            String coverageDetails,
            BigDecimal sumInsured,
            String currency,
            List<String> lfiIds
    ) {
        requirePresent(sector, "sector is required");
        String coverage = requireNonBlank(coverageDetails, "coverageDetails");
        requirePresent(sumInsured, "sumInsured is required");
        if (sumInsured.signum() <= 0) {
            throw new IllegalArgumentException("sumInsured must be positive");
        }
        String normCurrency = requireNonBlank(currency, "currency").toUpperCase(Locale.ROOT);
        requirePresent(lfiIds, "lfiIds are required");
        if (lfiIds.isEmpty()) {
            throw new IllegalArgumentException("lfiIds must not be empty");
        }
        String joinedLfis = String.join(",", lfiIds.stream()
                .map(id -> requireNonBlank(id, "lfiId").toUpperCase(Locale.ROOT))
                .toList());
        String canonical = sector.name() + "|" + coverage + "|"
                + sumInsured.stripTrailingZeros().toPlainString() + "|" + normCurrency + "|" + joinedLfis;
        return sha256Hex(canonical);
    }

    public InsuranceQuoteRequest acceptQuote(
            String quoteId,
            String humanSubject,
            String hmacSignature,
            Instant now
    ) {
        String normalizedQuoteId = requireNonBlank(quoteId, "quoteId");
        String normalizedHuman = requireNonBlank(humanSubject, "acceptedBy");
        if (status != InsuranceQuoteStatus.QUOTED) {
            throw new InsuranceStateConflictException(
                    "Quote acceptance is only allowed from QUOTED state (current=" + status + ")");
        }
        boolean quoteFound = quotes.stream().anyMatch(q -> q.quoteId().equals(normalizedQuoteId));
        if (!quoteFound) {
            throw new InsuranceRequestNotFoundException("Quote not found in request: " + normalizedQuoteId);
        }
        List<InsuranceWebhookEvent> events = new ArrayList<>(webhookEvents);
        events.add(new InsuranceWebhookEvent(
                "evt-acc-" + quoteRequestId,
                "ce-" + UUID.randomUUID(),
                "ae.opf.insurance.quote.accepted.v1",
                "00-" + sha256Hex(quoteRequestId).substring(0, 32) + "-" + sha256Hex(normalizedQuoteId).substring(0, 16) + "-01",
                requireNonBlank(hmacSignature, "hmacSignature"),
                "DELIVERED",
                1,
                now
        ));
        return new InsuranceQuoteRequest(
                quoteRequestId,
                consentId,
                idempotencyKey,
                sector,
                coverageDetails,
                sumInsured,
                currency,
                quotes,
                bestQuoteId,
                normalizedQuoteId,
                normalizedHuman,
                issuedPolicyNumber,
                InsuranceQuoteStatus.QUOTE_ACCEPTED,
                events,
                requestFingerprint,
                version + 1,
                createdAt,
                now
        );
    }

    public InsuranceQuoteRequest recordIssuance(
            String eventId,
            String policyNumber,
            String traceparent,
            String hmacSignature,
            Instant now
    ) {
        String normalizedEventId = requireNonBlank(eventId, "eventId");
        String normalizedPolicyNumber = requireNonBlank(policyNumber, "issuedPolicyNumber");
        if (webhookEvents.stream().anyMatch(evt -> evt.eventId().equals(normalizedEventId))) {
            return this;
        }
        if (status != InsuranceQuoteStatus.QUOTE_ACCEPTED) {
            throw new InsuranceStateConflictException(
                    "Policy issuance requires QUOTE_ACCEPTED state (current=" + status + ")");
        }
        String effectiveTrace = (traceparent == null || traceparent.isBlank())
                ? "00-" + sha256Hex(normalizedEventId).substring(0, 32) + "-0000000000000001-01"
                : traceparent.trim();
        List<InsuranceWebhookEvent> events = new ArrayList<>(webhookEvents);
        events.add(new InsuranceWebhookEvent(
                normalizedEventId,
                "ce-" + UUID.randomUUID(),
                "ae.opf.insurance.policy.issued.v1",
                effectiveTrace,
                requireNonBlank(hmacSignature, "hmacSignature"),
                "DELIVERED",
                1,
                now
        ));
        return new InsuranceQuoteRequest(
                quoteRequestId,
                consentId,
                idempotencyKey,
                sector,
                coverageDetails,
                sumInsured,
                currency,
                quotes,
                bestQuoteId,
                acceptedQuoteId,
                acceptedBy,
                normalizedPolicyNumber,
                InsuranceQuoteStatus.ISSUED,
                events,
                requestFingerprint,
                version + 1,
                createdAt,
                now
        );
    }

    public InsuranceQuoteRequest bumpVersionForTest() {
        return new InsuranceQuoteRequest(
                quoteRequestId,
                consentId,
                idempotencyKey,
                sector,
                coverageDetails,
                sumInsured,
                currency,
                quotes,
                bestQuoteId,
                acceptedQuoteId,
                acceptedBy,
                issuedPolicyNumber,
                status,
                webhookEvents,
                requestFingerprint,
                version + 99,
                createdAt,
                updatedAt
        );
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

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static <T> T requirePresent(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }
}
