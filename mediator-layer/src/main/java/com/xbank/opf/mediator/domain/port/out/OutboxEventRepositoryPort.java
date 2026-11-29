package com.xbank.opf.mediator.domain.port.out;

import com.xbank.opf.mediator.domain.model.OutboxEvent;

import java.util.List;
import java.util.Optional;

public interface OutboxEventRepositoryPort {

    OutboxEvent save(OutboxEvent event);

    Optional<OutboxEvent> findById(String eventId);

    List<OutboxEvent> findDispatchableEvents();
}
