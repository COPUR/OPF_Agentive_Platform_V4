package com.xbank.opf.patterns.harness.semanticcache;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class InMemorySemanticCacheTelemetry implements SemanticCacheTelemetryPort {

    private final CopyOnWriteArrayList<SemanticCacheTelemetryEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public void record(SemanticCacheTelemetryEvent event) {
        events.add(event);
    }

    public List<SemanticCacheTelemetryEvent> events() {
        return List.copyOf(events);
    }
}
