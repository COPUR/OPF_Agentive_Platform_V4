package com.xbank.opf.mediator.infrastructure.adapter.out;

import com.xbank.opf.mediator.domain.model.OutboxEvent;
import com.xbank.opf.mediator.domain.port.out.OutboxPublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class LoggingOutboxPublisherAdapter implements OutboxPublisherPort {

    private static final Logger log = LoggerFactory.getLogger(LoggingOutboxPublisherAdapter.class);
    private final List<OutboxEvent> publishedEvents = new CopyOnWriteArrayList<>();

    @Override
    public void publish(OutboxEvent event) {
        publishedEvents.add(event);
        log.info(
                "mediator_outbox_published eventId={} aggregateId={} eventType={} idempotencyKey={} traceId={} epoch={}",
                event.eventId(),
                event.aggregateId(),
                event.eventType(),
                event.idempotencyKey(),
                event.traceId(),
                event.epoch()
        );
    }

    public List<OutboxEvent> publishedEvents() {
        return List.copyOf(publishedEvents);
    }
}
