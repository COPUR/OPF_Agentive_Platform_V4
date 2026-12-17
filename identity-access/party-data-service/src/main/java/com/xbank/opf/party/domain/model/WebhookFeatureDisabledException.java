package com.xbank.opf.party.domain.model;

public class WebhookFeatureDisabledException extends RuntimeException {
    public WebhookFeatureDisabledException(String message) {
        super(message);
    }
}
