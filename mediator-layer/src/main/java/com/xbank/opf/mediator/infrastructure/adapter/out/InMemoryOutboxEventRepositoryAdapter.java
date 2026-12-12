package com.xbank.opf.mediator.infrastructure.adapter.out;

import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.port.out.OutboxEventRepositoryPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Repository
@ConditionalOnProperty(name = "opf.mediator.persistence.mode", havingValue = "memory", matchIfMissing = true)
public class InMemoryOutboxEventRepositoryAdapter implements OutboxEventRepositoryPort {

    private final ConcurrentMap<String, OutboxEvent> events = new ConcurrentHashMap<>();

    @Override
    public OutboxEvent save(OutboxEvent event) {
        events.put(event.eventId(), event);
        return event;
    }

    @Override
    public Optional<OutboxEvent> findById(String eventId) {
        return Optional.ofNullable(events.get(eventId));
    }

    @Override
    public List<OutboxEvent> findDispatchableEvents() {
        return events.values().stream()
                .filter(OutboxEvent::isDispatchable)
                .sorted(Comparator.comparing(OutboxEvent::createdAt).thenComparing(OutboxEvent::eventId))
                .toList();
    }

    public List<OutboxEvent> findAll() {
        return List.copyOf(events.values());
    }
}
