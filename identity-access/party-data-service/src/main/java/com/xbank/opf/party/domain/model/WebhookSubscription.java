package com.xbank.opf.party.domain.model;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

public record WebhookSubscription(
        String subscriptionId,
        String consentId,
        String idempotencyKey,
        String callbackUrl,
        List<String> eventTypes,
        String signingKeyAlias,
        String status,
        String requestFingerprint,
        Instant createdAt
) {
    public WebhookSubscription {
        subscriptionId = requireNonBlank(subscriptionId, "subscriptionId");
        consentId = requireNonBlank(consentId, "consentId");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        callbackUrl = requireHttpsUrl(callbackUrl);
        if (eventTypes == null || eventTypes.isEmpty()) {
            throw new IllegalArgumentException("eventTypes must not be empty");
        }
        eventTypes = eventTypes.stream()
                .map(e -> requireNonBlank(e, "eventType"))
                .toList();
        signingKeyAlias = requireNonBlank(signingKeyAlias, "signingKeyAlias");
        status = requireNonBlank(status, "status");
        requestFingerprint = requireNonBlank(requestFingerprint, "requestFingerprint");
        if (createdAt == null) {
            throw new IllegalArgumentException("createdAt is required");
        }
    }

    public static String computeRequestFingerprint(
            String callbackUrl,
            List<String> eventTypes,
            String signingKeyAlias
    ) {
        String url = requireHttpsUrl(callbackUrl);
        if (eventTypes == null || eventTypes.isEmpty()) {
            throw new IllegalArgumentException("eventTypes must not be empty");
        }
        String events = String.join(",", eventTypes.stream().map(e -> requireNonBlank(e, "eventType")).toList());
        String alias = requireNonBlank(signingKeyAlias, "signingKeyAlias");
        return sha256Hex(url + "|" + events + "|" + alias);
    }

    private static String requireHttpsUrl(String url) {
        String trimmed = requireNonBlank(url, "callbackUrl");
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid callbackUrl syntax");
        }
        if (uri.getScheme() == null || !"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("Webhook callbackUrl must use https:// with a valid host");
        }
        return trimmed;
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
