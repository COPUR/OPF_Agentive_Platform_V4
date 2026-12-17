package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.WebhookDelivery;
import com.xbank.opf.party.domain.model.WebhookSubscription;
import java.util.List;
import java.util.Optional;

public interface WebhookRepositoryPort {

    WebhookSubscription saveSubscription(WebhookSubscription subscription);

    Optional<WebhookSubscription> findSubscriptionById(String subscriptionId);

    Optional<WebhookSubscription> findSubscriptionByIdempotencyKey(String consentId, String idempotencyKey);

    List<WebhookSubscription> findSubscriptionsByConsent(String consentId, int limit);

    WebhookDelivery saveDelivery(WebhookDelivery delivery);

    boolean compareAndSetDelivery(WebhookDelivery updated, long expectedVersion);

    Optional<WebhookDelivery> findDeliveryById(String deliveryId);

    Optional<WebhookDelivery> findDeliveryByCeId(String subscriptionId, String ceId);

    List<WebhookDelivery> findDeliveriesByConsent(String consentId, int limit);
}
