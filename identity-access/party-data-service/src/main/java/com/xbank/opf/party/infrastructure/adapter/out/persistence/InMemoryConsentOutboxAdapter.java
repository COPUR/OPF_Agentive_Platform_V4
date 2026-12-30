package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentOutboxEvent;
import com.xbank.opf.party.domain.port.out.ConsentOutboxPort;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;

@Component
public class InMemoryConsentOutboxAdapter implements ConsentOutboxPort {

    private final List<ConsentOutboxEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public ConsentOutboxEvent save(ConsentOutboxEvent event) {
        events.add(event);
        return event;
    }

    @Override
    public List<ConsentOutboxEvent> findByConsentId(String consentId) {
        return events.stream()
                .filter(e -> e.consentId().equals(consentId))
                .toList();
    }
}
