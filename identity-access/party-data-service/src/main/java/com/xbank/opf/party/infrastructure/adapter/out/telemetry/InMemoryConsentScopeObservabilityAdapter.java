package com.xbank.opf.party.infrastructure.adapter.out.telemetry;

import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.port.out.ConsentScopeObservabilityPort;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Thread-safe bounded observability adapter maintaining fixed-window latency percentiles,
 * classified failure counters, bounded recent-failure ring buffer, and structured stdout telemetry
 * logging without raw credential or PII leakage (OPF-147).
 */
@Component
public class InMemoryConsentScopeObservabilityAdapter implements ConsentScopeObservabilityPort {

    private static final Logger LOGGER = LoggerFactory.getLogger(InMemoryConsentScopeObservabilityAdapter.class);
    private static final int DEFAULT_MAX_RETAINED_FAILURES = 500;
    private static final int MAX_LATENCY_WINDOW = 1024;

    private final int maxRetainedFailures;
    private final Deque<ConsentScopeTelemetryEvent> recentFailures = new ArrayDeque<>();
    private final long[] latencyWindow = new long[MAX_LATENCY_WINDOW];
    private final Map<String, Long> reasonCodeCounts = new LinkedHashMap<>();
    private final Map<String, Long> failureCategoryCounts = new LinkedHashMap<>();

    private int latencySampleCount = 0;
    private int latencyWriteIndex = 0;
    private long totalRequests = 0L;
    private long grantedCount = 0L;
    private long deniedCount = 0L;
    private long conflictCount = 0L;
    private long revocationCount = 0L;
    private long maxLatencyMicros = 0L;

    public InMemoryConsentScopeObservabilityAdapter() {
        this(DEFAULT_MAX_RETAINED_FAILURES);
    }

    public InMemoryConsentScopeObservabilityAdapter(int maxRetainedFailures) {
        if (maxRetainedFailures < 1 || maxRetainedFailures > DEFAULT_MAX_RETAINED_FAILURES) {
            throw new IllegalArgumentException(
                    "maxRetainedFailures must be between 1 and " + DEFAULT_MAX_RETAINED_FAILURES);
        }
        this.maxRetainedFailures = maxRetainedFailures;
    }

    @Override
    public synchronized void record(ConsentScopeTelemetryEvent event) {
        Objects.requireNonNull(event, "event is required");
        totalRequests++;
        if (event.outcome() == ConsentScopeEnforcementDecision.Outcome.GRANTED) {
            grantedCount++;
            if ("CONSENT_REVOKED_ATOMIC".equals(event.reasonCode())) {
                revocationCount++;
            }
        } else {
            deniedCount++;
            if (event.httpStatus() == 409) {
                conflictCount++;
            }
            if (recentFailures.size() >= maxRetainedFailures) {
                recentFailures.removeFirst();
            }
            recentFailures.addLast(event);
        }

        reasonCodeCounts.merge(event.reasonCode(), 1L, Long::sum);
        failureCategoryCounts.merge(event.failureCategory().name(), 1L, Long::sum);

        long latency = event.latencyMicros();
        if (latency > maxLatencyMicros) {
            maxLatencyMicros = latency;
        }
        latencyWindow[latencyWriteIndex] = latency;
        latencyWriteIndex = (latencyWriteIndex + 1) % MAX_LATENCY_WINDOW;
        if (latencySampleCount < MAX_LATENCY_WINDOW) {
            latencySampleCount++;
        }

        logStructuredEvent(event);
    }

    @Override
    public synchronized ConsentObservabilitySnapshot snapshot(
            int maxRecentFailures,
            boolean auditChainVerified,
            double alertDenialRateThreshold,
            int minAlertSamples,
            long externalSinkFailures,
            Instant capturedAt
    ) {
        double denialRate = totalRequests == 0L ? 0.0d : ((double) deniedCount / (double) totalRequests);
        String healthStatus = ConsentObservabilitySnapshot.evaluateHealthStatus(
                auditChainVerified,
                totalRequests,
                denialRate,
                alertDenialRateThreshold,
                minAlertSamples,
                externalSinkFailures
        );
        List<ConsentScopeTelemetryEvent> boundedFailures = tailList(recentFailures, maxRecentFailures);
        return new ConsentObservabilitySnapshot(
                healthStatus,
                auditChainVerified,
                totalRequests,
                grantedCount,
                deniedCount,
                conflictCount,
                revocationCount,
                denialRate,
                maxLatencyMicros,
                computeP95LatencyMicros(),
                externalSinkFailures,
                reasonCodeCounts,
                failureCategoryCounts,
                boundedFailures,
                capturedAt
        );
    }

    @Override
    public synchronized List<ConsentScopeTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems) {
        List<ConsentScopeTelemetryEvent> matched = new ArrayList<>();
        for (ConsentScopeTelemetryEvent event : recentFailures) {
            if (Objects.equals(consentId, event.consentId())) {
                matched.add(event);
            }
        }
        return tailList(matched, maxItems);
    }

    private long computeP95LatencyMicros() {
        if (latencySampleCount == 0) {
            return 0L;
        }
        long[] copy = Arrays.copyOf(latencyWindow, latencySampleCount);
        Arrays.sort(copy);
        int idx = Math.max(0, (int) Math.ceil(0.95d * latencySampleCount) - 1);
        return copy[idx];
    }

    private static List<ConsentScopeTelemetryEvent> tailList(
            Iterable<ConsentScopeTelemetryEvent> source,
            int limit
    ) {
        List<ConsentScopeTelemetryEvent> all = new ArrayList<>();
        for (ConsentScopeTelemetryEvent event : source) {
            all.add(event);
        }
        int effectiveLimit = Math.max(0, limit);
        if (all.size() <= effectiveLimit) {
            return List.copyOf(all);
        }
        return List.copyOf(all.subList(all.size() - effectiveLimit, all.size()));
    }

    private static void logStructuredEvent(ConsentScopeTelemetryEvent event) {
        if (event.outcome() == ConsentScopeEnforcementDecision.Outcome.GRANTED) {
            LOGGER.info(
                    "consent_scope_enforcement op={} consentId={} clientId={} interactionId={} traceId={} outcome={} reasonCode={} category={} httpStatus={} latencyMicros={} auditId={} auditHash={}",
                    event.operation(),
                    event.consentId(),
                    event.clientId(),
                    event.interactionId(),
                    event.traceId(),
                    event.outcome(),
                    event.reasonCode(),
                    event.failureCategory(),
                    event.httpStatus(),
                    event.latencyMicros(),
                    event.auditId(),
                    event.auditHash()
            );
        } else {
            LOGGER.warn(
                    "consent_scope_enforcement op={} consentId={} clientId={} interactionId={} traceId={} outcome={} reasonCode={} category={} retryable={} httpStatus={} latencyMicros={} auditId={} auditHash={}",
                    event.operation(),
                    event.consentId(),
                    event.clientId(),
                    event.interactionId(),
                    event.traceId(),
                    event.outcome(),
                    event.reasonCode(),
                    event.failureCategory(),
                    event.retryable(),
                    event.httpStatus(),
                    event.latencyMicros(),
                    event.auditId(),
                    event.auditHash()
            );
        }
    }
}
