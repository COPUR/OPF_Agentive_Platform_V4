package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentEventRecord;
import com.xbank.opf.party.domain.model.ConsentLifecycleOutboxEvent;
import com.xbank.opf.party.domain.port.out.ConsentEventsRepositoryPort;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;

@Component
public class InMemoryConsentEventsAdapter implements ConsentEventsRepositoryPort {

    private final Map<String, AugmentIdempotencyEntry> augmentIdempotency = new ConcurrentHashMap<>();
    private final Map<String, EventDeduplicationEntry> processedEvents = new ConcurrentHashMap<>();
    private final Map<String, ConsentEventRecord> consentRecords = new ConcurrentHashMap<>();
    private final List<ConsentLifecycleOutboxEvent> outboxEvents = new CopyOnWriteArrayList<>();

    @Override
    public Optional<AugmentIdempotencyEntry> findAugmentIdempotency(String idempotencyKey) {
        return Optional.ofNullable(augmentIdempotency.get(idempotencyKey));
    }

    @Override
    public void saveAugmentIdempotency(AugmentIdempotencyEntry entry) {
        augmentIdempotency.put(entry.idempotencyKey(), entry);
    }

    @Override
    public Optional<EventDeduplicationEntry> findProcessedEvent(String eventId) {
        return Optional.ofNullable(processedEvents.get(eventId));
    }

    @Override
    public void saveProcessedEvent(EventDeduplicationEntry entry) {
        processedEvents.put(entry.eventId(), entry);
    }

    @Override
    public ConsentEventRecord saveConsentRecord(ConsentEventRecord record) {
        consentRecords.put(record.consentId(), record);
        return record;
    }

    @Override
    public Optional<ConsentEventRecord> findConsentRecord(String consentId) {
        return Optional.ofNullable(consentRecords.get(consentId));
    }

    @Override
    public int countConsentRecords() {
        return consentRecords.size();
    }

    @Override
    public ConsentLifecycleOutboxEvent saveOutboxEvent(ConsentLifecycleOutboxEvent event) {
        outboxEvents.add(event);
        return event;
    }

    @Override
    public List<ConsentLifecycleOutboxEvent> listOutboxEvents(int limit) {
        return outboxEvents.stream()
                .limit(Math.max(1, limit))
                .toList();
    }
}
