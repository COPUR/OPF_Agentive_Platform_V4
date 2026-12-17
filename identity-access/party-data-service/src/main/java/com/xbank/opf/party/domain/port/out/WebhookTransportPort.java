package com.xbank.opf.party.domain.port.out;

public interface WebhookTransportPort {

    DeliveryOutcome deliver(String callbackUrl, String signature, String ceId, String ceType, String traceparent, String payloadJson);

    record DeliveryOutcome(boolean delivered, int httpStatus, String detail) {
    }
}
