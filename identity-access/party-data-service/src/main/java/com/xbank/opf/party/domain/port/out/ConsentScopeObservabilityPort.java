package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Outbound hexagonal port for recording redacted consent scope enforcement telemetry and
 * producing bounded operational diagnostics snapshots (OPF-147).
 */
public interface ConsentScopeObservabilityPort {

    void record(ConsentScopeTelemetryEvent event);

    ConsentObservabilitySnapshot snapshot(
            int maxRecentFailures,
            boolean auditChainVerified,
            double alertDenialRateThreshold,
            int minAlertSamples,
            long externalSinkFailures,
            Instant capturedAt
    );

    List<ConsentScopeTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems);

    static ConsentScopeObservabilityPort noop() {
        return new ConsentScopeObservabilityPort() {
            @Override
            public void record(ConsentScopeTelemetryEvent event) {
                // Intentionally empty no-op telemetry sink for legacy 4-arg service callers.
            }

            @Override
            public ConsentObservabilitySnapshot snapshot(
                    int maxRecentFailures,
                    boolean auditChainVerified,
                    double alertDenialRateThreshold,
                    int minAlertSamples,
                    long externalSinkFailures,
                    Instant capturedAt
            ) {
                String health = ConsentObservabilitySnapshot.evaluateHealthStatus(
                        auditChainVerified, 0L, 0.0d, alertDenialRateThreshold, minAlertSamples, externalSinkFailures);
                return new ConsentObservabilitySnapshot(
                        health,
                        auditChainVerified,
                        0L,
                        0L,
                        0L,
                        0L,
                        0L,
                        0.0d,
                        0L,
                        0L,
                        externalSinkFailures,
                        Map.of(),
                        Map.of(),
                        List.of(),
                        capturedAt
                );
            }

            @Override
            public List<ConsentScopeTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems) {
                return List.of();
            }
        };
    }
}
