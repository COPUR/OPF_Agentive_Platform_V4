package com.xbank.opf.party.domain.model;

import java.time.Instant;

public record TppAuditEvent(String eventType, String actor, String note, Instant occurredAt) {
    public TppAuditEvent {
        if (eventType == null || eventType.isBlank()) {
            throw new TppAdmissionException("Audit event type is required");
        }
        if (actor == null || actor.isBlank()) {
            throw new TppAdmissionException("Audit actor is required");
        }
        if (occurredAt == null) {
            throw new TppAdmissionException("Audit event time is required");
        }
        eventType = eventType.trim();
        actor = actor.trim();
        note = note == null ? "" : note.trim();
    }

    public static TppAuditEvent of(String eventType, String actor, String note, Instant occurredAt) {
        return new TppAuditEvent(eventType, actor, note, occurredAt);
    }
}
