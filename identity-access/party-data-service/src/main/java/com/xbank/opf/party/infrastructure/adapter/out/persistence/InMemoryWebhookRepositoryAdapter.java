package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.WebhookDelivery;
import com.xbank.opf.party.domain.model.WebhookSubscription;
import com.xbank.opf.party.domain.port.out.WebhookRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryWebhookRepositoryAdapter implements WebhookRepositoryPort {

    private final ConcurrentMap<String, WebhookSubscription> subscriptions = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, WebhookDelivery> deliveries = new ConcurrentHashMap<>();

    @Override
    public WebhookSubscription saveSubscription(WebhookSubscription subscription) {
        subscriptions.put(subscription.subscriptionId(), subscription);
        return subscription;
    }

    @Override
    public Optional<WebhookSubscription> findSubscriptionById(String subscriptionId) {
        return Optional.ofNullable(subscriptions.get(subscriptionId));
    }

    @Override
    public Optional<WebhookSubscription> findSubscriptionByIdempotencyKey(String consentId, String idempotencyKey) {
        return subscriptions.values().stream()
                .filter(s -> s.consentId().equals(consentId) && s.idempotencyKey().equals(idempotencyKey))
                .findFirst();
    }

    @Override
    public List<WebhookSubscription> findSubscriptionsByConsent(String consentId, int limit) {
        return subscriptions.values().stream()
                .filter(s -> s.consentId().equals(consentId))
                .sorted(Comparator.comparing(WebhookSubscription::createdAt)
                        .thenComparing(WebhookSubscription::subscriptionId))
                .limit(Math.max(1, limit))
                .toList();
    }

    @Override
    public WebhookDelivery saveDelivery(WebhookDelivery delivery) {
        deliveries.put(delivery.deliveryId(), delivery);
        return delivery;
    }

    @Override
    public boolean compareAndSetDelivery(WebhookDelivery updated, long expectedVersion) {
        WebhookDelivery existing = deliveries.get(updated.deliveryId());
        if (existing == null || existing.version() != expectedVersion) {
            return false;
        }
        return deliveries.replace(updated.deliveryId(), existing, updated);
    }

    @Override
    public Optional<WebhookDelivery> findDeliveryById(String deliveryId) {
        return Optional.ofNullable(deliveries.get(deliveryId));
    }

    @Override
    public Optional<WebhookDelivery> findDeliveryByCeId(String subscriptionId, String ceId) {
        return deliveries.values().stream()
                .filter(d -> d.subscriptionId().equals(subscriptionId) && d.ceId().equals(ceId))
                .findFirst();
    }

    @Override
    public List<WebhookDelivery> findDeliveriesByConsent(String consentId, int limit) {
        return deliveries.values().stream()
                .filter(d -> d.consentId().equals(consentId))
                .sorted(Comparator.comparing(WebhookDelivery::createdAt)
                        .thenComparing(WebhookDelivery::deliveryId))
                .limit(Math.max(1, limit))
                .toList();
    }
}
