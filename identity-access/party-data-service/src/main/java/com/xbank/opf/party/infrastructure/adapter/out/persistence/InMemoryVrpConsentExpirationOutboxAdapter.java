package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.VrpConsentExpirationOutboxEvent;
import com.xbank.opf.party.domain.port.out.VrpConsentExpirationOutboxPort;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;

@Component
public class InMemoryVrpConsentExpirationOutboxAdapter implements VrpConsentExpirationOutboxPort {

    private final List<VrpConsentExpirationOutboxEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public VrpConsentExpirationOutboxEvent save(VrpConsentExpirationOutboxEvent event) {
        events.add(event);
        return event;
    }

    @Override
    public List<VrpConsentExpirationOutboxEvent> findByConsentId(String consentId) {
        return events.stream()
                .filter(e -> e.consentId().equals(consentId))
                .toList();
    }
}
