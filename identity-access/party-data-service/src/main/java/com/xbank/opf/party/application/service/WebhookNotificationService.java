package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ManageWebhooksUseCase;
import com.xbank.opf.party.domain.model.WebhookDelivery;
import com.xbank.opf.party.domain.model.WebhookFeatureDisabledException;
import com.xbank.opf.party.domain.model.WebhookIdempotencyConflictException;
import com.xbank.opf.party.domain.model.WebhookLimitExceededException;
import com.xbank.opf.party.domain.model.WebhookNotFoundException;
import com.xbank.opf.party.domain.model.WebhookStateConflictException;
import com.xbank.opf.party.domain.model.WebhookSubscription;
import com.xbank.opf.party.domain.port.out.WebhookRepositoryPort;
import com.xbank.opf.party.domain.port.out.WebhookSignerPort;
import com.xbank.opf.party.domain.port.out.WebhookTransportPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates OF-21 signed TPP webhook subscriptions, CloudEvents delivery (ceId, ceType,
 * traceparent, mandateId), exponential retry transitions, DLQ escalation, and bounded reads.
 */
public class WebhookNotificationService implements ManageWebhooksUseCase {

    private static final String REQUIRED_WEBHOOK_SCOPE = "webhooks";

    private final ManageConsentUseCase manageConsentUseCase;
    private final WebhookRepositoryPort repositoryPort;
    private final WebhookSignerPort signerPort;
    private final WebhookTransportPort transportPort;
    private final int maxItems;
    private final int maxRetryAttempts;
    private final boolean webhooksEnabled;
    private final Clock clock;

    public WebhookNotificationService(
            ManageConsentUseCase manageConsentUseCase,
            WebhookRepositoryPort repositoryPort,
            WebhookSignerPort signerPort,
            WebhookTransportPort transportPort,
            int maxItems,
            int maxRetryAttempts,
            boolean webhooksEnabled
    ) {
        this(manageConsentUseCase, repositoryPort, signerPort, transportPort,
                maxItems, maxRetryAttempts, webhooksEnabled, Clock.systemUTC());
    }

    WebhookNotificationService(
            ManageConsentUseCase manageConsentUseCase,
            WebhookRepositoryPort repositoryPort,
            WebhookSignerPort signerPort,
            WebhookTransportPort transportPort,
            int maxItems,
            int maxRetryAttempts,
            boolean webhooksEnabled,
            Clock clock
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.repositoryPort = Objects.requireNonNull(repositoryPort, "repositoryPort is required");
        this.signerPort = Objects.requireNonNull(signerPort, "signerPort is required");
        this.transportPort = Objects.requireNonNull(transportPort, "transportPort is required");
        if (maxItems < 1 || maxRetryAttempts < 1) {
            throw new IllegalArgumentException("maxItems and maxRetryAttempts must be >= 1");
        }
        this.maxItems = maxItems;
        this.maxRetryAttempts = maxRetryAttempts;
        this.webhooksEnabled = webhooksEnabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public WebhookSubscription registerSubscription(
            String consentId,
            String idempotencyKey,
            String callbackUrl,
            List<String> eventTypes,
            String signingKeyAlias
    ) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_WEBHOOK_SCOPE);

        if (eventTypes == null || eventTypes.isEmpty()) {
            throw new IllegalArgumentException("eventTypes must not be empty");
        }
        if (eventTypes.size() > maxItems) {
            throw new WebhookLimitExceededException(
                    "Webhook eventTypes count " + eventTypes.size() + " exceeds configured cap " + maxItems);
        }

        String fingerprint = WebhookSubscription.computeRequestFingerprint(callbackUrl, eventTypes, signingKeyAlias);
        Optional<WebhookSubscription> existing = repositoryPort.findSubscriptionByIdempotencyKey(
                normalizedConsentId, normalizedKey);
        if (existing.isPresent()) {
            if (!existing.get().requestFingerprint().equals(fingerprint)) {
                throw new WebhookIdempotencyConflictException(
                        "Idempotency-Key already used with a different webhook subscription: " + normalizedKey);
            }
            return existing.get();
        }

        WebhookSubscription subscription = new WebhookSubscription(
                "whsub-" + UUID.randomUUID(),
                normalizedConsentId,
                normalizedKey,
                callbackUrl,
                eventTypes,
                signingKeyAlias,
                "ACTIVE",
                fingerprint,
                clock.instant()
        );
        return repositoryPort.saveSubscription(subscription);
    }

    @Override
    public List<WebhookSubscription> listSubscriptions(String consentId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_WEBHOOK_SCOPE);
        return repositoryPort.findSubscriptionsByConsent(normalizedConsentId, maxItems);
    }

    @Override
    public WebhookDelivery dispatchEvent(
            String subscriptionId,
            String ceId,
            String ceType,
            String mandateId,
            String traceparent,
            String payloadJson
    ) {
        requireFeatureEnabled();
        String subId = requireNonBlank(subscriptionId, "subscriptionId is required");
        String normalizedCeId = requireNonBlank(ceId, "ceId is required");
        String normalizedCeType = requireNonBlank(ceType, "ceType is required");

        WebhookSubscription subscription = repositoryPort.findSubscriptionById(subId)
                .orElseThrow(() -> new WebhookNotFoundException("Webhook subscription not found: " + subId));
        manageConsentUseCase.validateAuthorizedConsent(subscription.consentId(), REQUIRED_WEBHOOK_SCOPE);

        if (!subscription.eventTypes().contains(normalizedCeType)) {
            throw new WebhookStateConflictException(
                    "Subscription " + subId + " is not subscribed to event type " + normalizedCeType);
        }

        Optional<WebhookDelivery> existing = repositoryPort.findDeliveryByCeId(subId, normalizedCeId);
        if (existing.isPresent()) {
            return existing.get();
        }

        Instant now = clock.instant();
        String payload = requireNonBlank(payloadJson, "payloadJson is required");
        String signature = signerPort.signPayload(
                subscription.signingKeyAlias(), normalizedCeId + "|" + normalizedCeType + "|" + payload);
        WebhookTransportPort.DeliveryOutcome outcome = transportPort.deliver(
                subscription.callbackUrl(), signature, normalizedCeId, normalizedCeType, traceparent, payload);

        WebhookDelivery delivery = WebhookDelivery.createInitial(
                "whdel-" + UUID.randomUUID(),
                subId,
                subscription.consentId(),
                normalizedCeId,
                normalizedCeType,
                traceparent,
                mandateId,
                payload,
                signature,
                outcome.delivered(),
                outcome.httpStatus(),
                outcome.detail(),
                maxRetryAttempts,
                now
        );
        return repositoryPort.saveDelivery(delivery);
    }

    @Override
    public WebhookDelivery retryDelivery(String deliveryId) {
        requireFeatureEnabled();
        String delivId = requireNonBlank(deliveryId, "deliveryId is required");
        WebhookDelivery current = repositoryPort.findDeliveryById(delivId)
                .orElseThrow(() -> new WebhookNotFoundException("Webhook delivery not found: " + delivId));
        manageConsentUseCase.validateAuthorizedConsent(current.consentId(), REQUIRED_WEBHOOK_SCOPE);
        current.ensureRetryable();

        WebhookSubscription subscription = repositoryPort.findSubscriptionById(current.subscriptionId())
                .orElseThrow(() -> new WebhookNotFoundException(
                        "Webhook subscription not found: " + current.subscriptionId()));

        WebhookTransportPort.DeliveryOutcome outcome = transportPort.deliver(
                subscription.callbackUrl(),
                current.hmacSignature(),
                current.ceId(),
                current.ceType(),
                current.traceparent(),
                current.payloadJson()
        );
        WebhookDelivery updated = current.applyRetryOutcome(
                outcome.delivered(), outcome.httpStatus(), outcome.detail(), maxRetryAttempts, clock.instant());
        if (!repositoryPort.compareAndSetDelivery(updated, current.version())) {
            throw new WebhookStateConflictException("Concurrent modification on webhook retry: " + delivId);
        }
        return updated;
    }

    @Override
    public List<WebhookDelivery> listDeliveries(String consentId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_WEBHOOK_SCOPE);
        return repositoryPort.findDeliveriesByConsent(normalizedConsentId, maxItems);
    }

    private void requireFeatureEnabled() {
        if (!webhooksEnabled) {
            throw new WebhookFeatureDisabledException(
                    "Webhook notifications feature is disabled (OPF_WEBHOOK_ENABLED=false)");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
