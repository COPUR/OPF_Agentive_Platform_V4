package com.xbank.opf.mediator.domain.port.out;

import com.xbank.opf.mediator.domain.model.OutboxEvent;

public interface OutboxPublisherPort {

    void publish(OutboxEvent event);
}
