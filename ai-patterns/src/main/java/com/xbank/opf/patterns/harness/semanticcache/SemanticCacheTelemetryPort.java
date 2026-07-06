package com.xbank.opf.patterns.harness.semanticcache;

public interface SemanticCacheTelemetryPort {
    void record(SemanticCacheTelemetryEvent event);
}
