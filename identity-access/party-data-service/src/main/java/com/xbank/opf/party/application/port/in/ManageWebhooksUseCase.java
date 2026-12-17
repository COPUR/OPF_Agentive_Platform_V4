package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.WebhookDelivery;
import com.xbank.opf.party.domain.model.WebhookSubscription;
import java.util.List;

public interface ManageWebhooksUseCase {

    WebhookSubscription registerSubscription(
            String consentId,
            String idempotencyKey,
            String callbackUrl,
            List<String> eventTypes,
            String signingKeyAlias
    );

    List<WebhookSubscription> listSubscriptions(String consentId);

    WebhookDelivery dispatchEvent(
            String subscriptionId,
            String ceId,
            String ceType,
            String mandateId,
            String traceparent,
            String payloadJson
    );

    WebhookDelivery retryDelivery(String deliveryId);

    List<WebhookDelivery> listDeliveries(String consentId);
}
