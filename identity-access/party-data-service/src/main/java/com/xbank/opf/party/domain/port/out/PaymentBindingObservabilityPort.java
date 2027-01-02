package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Outbound hexagonal port for recording redacted payment initiation consent binding telemetry
 * and producing bounded operational diagnostics snapshots (OPF-148).
 */
public interface PaymentBindingObservabilityPort {

    void record(PaymentBindingTelemetryEvent event);

    PaymentBindingObservabilitySnapshot snapshot(
            int maxRecentFailures,
            boolean auditChainVerified,
            double alertDenialRateThreshold,
            int minAlertSamples,
            long externalSinkFailures,
            Instant capturedAt
    );

    List<PaymentBindingTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems);

    static PaymentBindingObservabilityPort noop() {
        return new PaymentBindingObservabilityPort() {
            @Override
            public void record(PaymentBindingTelemetryEvent event) {
                // Intentionally empty no-op telemetry sink for legacy 4-arg service callers.
            }

            @Override
            public PaymentBindingObservabilitySnapshot snapshot(
                    int maxRecentFailures,
                    boolean auditChainVerified,
                    double alertDenialRateThreshold,
                    int minAlertSamples,
                    long externalSinkFailures,
                    Instant capturedAt
            ) {
                String health = PaymentBindingObservabilitySnapshot.evaluateHealthStatus(
                        auditChainVerified, 0L, 0.0d, alertDenialRateThreshold, minAlertSamples, externalSinkFailures);
                return new PaymentBindingObservabilitySnapshot(
                        health,
                        auditChainVerified,
                        0L,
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
            public List<PaymentBindingTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems) {
                return List.of();
            }
        };
    }
}
