package com.xbank.opf.party.domain.model;

public class WebhookStateConflictException extends RuntimeException {
    public WebhookStateConflictException(String message) {
        super(message);
    }
}
