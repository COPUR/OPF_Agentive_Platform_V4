package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentActionAugmentResult;
import com.xbank.opf.party.domain.model.ConsentEventRecord;
import com.xbank.opf.party.domain.model.ConsentLifecycleEventResult;
import com.xbank.opf.party.domain.model.ConsentLifecycleOutboxEvent;
import java.util.List;
import java.util.Optional;

/**
 * Outbound repository port for Ozone Connect consent actions, local lifecycle state, event deduplication, and evt.of.consent.v1 outbox.
 */
public interface ConsentEventsRepositoryPort {

    record AugmentIdempotencyEntry(String idempotencyKey, String fingerprint, ConsentActionAugmentResult result) {}

    record EventDeduplicationEntry(String eventId, String fingerprint, ConsentLifecycleEventResult result) {}

    Optional<AugmentIdempotencyEntry> findAugmentIdempotency(String idempotencyKey);

    void saveAugmentIdempotency(AugmentIdempotencyEntry entry);

    Optional<EventDeduplicationEntry> findProcessedEvent(String eventId);

    void saveProcessedEvent(EventDeduplicationEntry entry);

    ConsentEventRecord saveConsentRecord(ConsentEventRecord record);

    Optional<ConsentEventRecord> findConsentRecord(String consentId);

    int countConsentRecords();

    ConsentLifecycleOutboxEvent saveOutboxEvent(ConsentLifecycleOutboxEvent event);

    List<ConsentLifecycleOutboxEvent> listOutboxEvents(int limit);
}
