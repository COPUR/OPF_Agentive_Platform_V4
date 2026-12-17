package com.xbank.opf.party.domain.model;

public class WebhookIdempotencyConflictException extends RuntimeException {
    public WebhookIdempotencyConflictException(String message) {
        super(message);
    }
}
