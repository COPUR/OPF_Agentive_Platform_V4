package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.VrpSweepingOutboxEvent;
import com.xbank.opf.party.domain.port.out.VrpSweepingOutboxPort;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;

@Component
public class InMemoryVrpSweepingOutboxAdapter implements VrpSweepingOutboxPort {

    private final List<VrpSweepingOutboxEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public VrpSweepingOutboxEvent save(VrpSweepingOutboxEvent event) {
        events.add(event);
        return event;
    }

    @Override
    public List<VrpSweepingOutboxEvent> findByConsentId(String consentId) {
        return events.stream()
                .filter(e -> e.consentId().equals(consentId))
                .toList();
    }
}
