package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.ConsentActionAugmentResult;
import com.xbank.opf.party.domain.model.ConsentActionValidationResult;
import com.xbank.opf.party.domain.model.ConsentEventRecord;
import com.xbank.opf.party.domain.model.ConsentLifecycleEventResult;
import com.xbank.opf.party.domain.model.ConsentLifecycleOutboxEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Inbound application port for Ozone Connect v2.1 consent actions (validate/augment) and lifecycle events (POST/PATCH + outbox).
 */
public interface ManageConsentEventsActionsUseCase {

    ConsentActionValidationResult validateConsentAction(
            String consentId,
            String tppClientId,
            String consentType,
            List<String> permissions,
            Instant expirationDateTime,
            String currency
    );

    ConsentActionAugmentResult augmentConsentAction(
            String idempotencyKey,
            String consentId,
            String tppClientId,
            String customerId,
            String consentType,
            List<String> permissions,
            List<String> accountIds,
            Map<String, String> lfiMetadata
    );

    ConsentLifecycleEventResult postConsentEvent(
            String eventId,
            String consentId,
            String tppClientId,
            String consentType,
            String eventType,
            List<String> permissions,
            Instant expiresAt,
            String reason,
            Instant occurredAt
    );

    ConsentLifecycleEventResult patchConsentEvent(
            String eventId,
            String consentId,
            String eventType,
            Instant expiresAt,
            String reason,
            Instant occurredAt
    );

    ConsentEventRecord getConsentRecord(String consentId);

    List<ConsentLifecycleOutboxEvent> listOutboxEvents(int requestedLimit);
}
