package com.xbank.opf.party.domain.model;

public class WebhookLimitExceededException extends RuntimeException {
    public WebhookLimitExceededException(String message) {
        super(message);
    }
}
