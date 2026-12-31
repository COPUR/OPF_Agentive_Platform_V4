package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.MonitorOzoneServiceLevelsUseCase;
import com.xbank.opf.party.domain.model.OzoneEndpointGroup;
import com.xbank.opf.party.domain.model.OzoneEndpointSloSummary;
import com.xbank.opf.party.domain.model.OzoneSampleIngestionReceipt;
import com.xbank.opf.party.domain.model.OzoneServiceLevelPolicy;
import com.xbank.opf.party.domain.model.OzoneSloAlert;
import com.xbank.opf.party.domain.model.OzoneSloEvaluationReport;
import com.xbank.opf.party.domain.model.OzoneSloException;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.OzoneTrafficSource;
import com.xbank.opf.party.domain.model.ReleaseRolloutControlRecord;
import com.xbank.opf.party.domain.model.RolloutStageState;
import com.xbank.opf.party.domain.port.out.OzoneSloMonitoringPort;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Pure Java 25 application service evaluating synthetic and live Ozone Connect traffic against
 * published UAE Open Finance v2.1 service levels and rolling back active staged rollouts on breach.
 */
public final class OzoneServiceLevelMonitorService implements MonitorOzoneServiceLevelsUseCase {

    private final OzoneSloMonitoringPort monitoringPort;
    private final OzoneServiceLevelPolicy policy;
    private final int maxSamples;
    private final int maxAlerts;
    private final boolean enabled;
    private final Clock clock;

    public OzoneServiceLevelMonitorService(
            OzoneSloMonitoringPort monitoringPort,
            OzoneServiceLevelPolicy policy,
            int maxSamples,
            int maxAlerts,
            boolean enabled
    ) {
        this(monitoringPort, policy, maxSamples, maxAlerts, enabled, Clock.systemUTC());
    }

    public OzoneServiceLevelMonitorService(
            OzoneSloMonitoringPort monitoringPort,
            OzoneServiceLevelPolicy policy,
            int maxSamples,
            int maxAlerts,
            boolean enabled,
            Clock clock
    ) {
        this.monitoringPort = Objects.requireNonNull(monitoringPort, "monitoringPort");
        this.policy = Objects.requireNonNull(policy, "policy");
        if (maxSamples < 1) {
            throw new IllegalArgumentException("maxSamples must be >= 1");
        }
        if (maxAlerts < 1) {
            throw new IllegalArgumentException("maxAlerts must be >= 1");
        }
        this.maxSamples = maxSamples;
        this.maxAlerts = maxAlerts;
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public OzoneSampleIngestionReceipt recordTrafficSample(OzoneTrafficSample sample) {
        ensureEnabled();
        if (sample == null) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "Traffic sample is required");
        }
        OzoneEndpointGroup group = OzoneEndpointGroup.classify(sample.endpoint());
        boolean created = monitoringPort.recordSample(sample, maxSamples);
        return new OzoneSampleIngestionReceipt(
                sample.sampleId(),
                sample.endpoint(),
                group,
                sample.trafficSource(),
                !created,
                0,
                clock.instant()
        );
    }

    @Override
    public ReleaseRolloutControlRecord transitionReleaseStage(
            String idempotencyKey,
            String releaseId,
            RolloutStageState targetStage
    ) {
        ensureEnabled();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw OzoneSloException.badRequest("INVALID_ROLLOUT_TRANSITION", "idempotencyKey is required");
        }
        if (releaseId == null || releaseId.isBlank()) {
            throw OzoneSloException.badRequest("INVALID_ROLLOUT_TRANSITION", "releaseId is required");
        }
        if (targetStage == null) {
            throw OzoneSloException.badRequest("INVALID_ROLLOUT_TRANSITION", "targetStage is required");
        }

        String trimmedKey = idempotencyKey.trim();
        Optional<ReleaseRolloutControlRecord> existing = monitoringPort.findTransitionByIdempotencyKey(trimmedKey);
        if (existing.isPresent()) {
            return existing.get();
        }

        ReleaseRolloutControlRecord current = monitoringPort.currentRolloutState();
        if (!current.stage().canTransitionTo(targetStage)) {
            throw OzoneSloException.badRequest(
                    "ILLEGAL_ROLLOUT_STAGE_TRANSITION",
                    "Cannot transition release rollout from " + current.stage() + " to " + targetStage
            );
        }

        boolean flagEnabled = targetStage != RolloutStageState.ROLLED_BACK;
        String reason = targetStage == RolloutStageState.ROLLED_BACK ? "Manual operator rollback" : null;
        ReleaseRolloutControlRecord next = new ReleaseRolloutControlRecord(
                releaseId.trim(),
                targetStage,
                flagEnabled,
                reason,
                clock.instant()
        );
        return monitoringPort.saveRolloutState(trimmedKey, next);
    }

    @Override
    public OzoneSloEvaluationReport evaluateServiceLevels(Optional<String> evaluationIdempotencyKey) {
        ensureEnabled();
        List<OzoneTrafficSample> samples = monitoringPort.readSamplesSnapshot();

        Map<String, List<OzoneTrafficSample>> byEndpoint = new TreeMap<>();
        long syntheticTotal = 0L;
        long liveTotal = 0L;
        long availableTotal = 0L;
        long errorTotal = 0L;
        long dqValidTotal = 0L;
        List<Long> allLatencies = new ArrayList<>(samples.size());

        for (OzoneTrafficSample s : samples) {
            byEndpoint.computeIfAbsent(s.endpoint(), k -> new ArrayList<>()).add(s);
            if (s.trafficSource() == OzoneTrafficSource.SYNTHETIC) {
                syntheticTotal++;
            } else {
                liveTotal++;
            }
            if (s.isAvailable()) {
                availableTotal++;
            }
            if (s.isServerError()) {
                errorTotal++;
            }
            if (s.dataQualityValid()) {
                dqValidTotal++;
            }
            allLatencies.add(s.responseTimeMs());
        }

        List<OzoneEndpointSloSummary> summaries = new ArrayList<>(byEndpoint.size());
        List<String> breachedEndpoints = new ArrayList<>();
        Set<String> allBreachedMetrics = new LinkedHashSet<>();

        for (Map.Entry<String, List<OzoneTrafficSample>> entry : byEndpoint.entrySet()) {
            String endpoint = entry.getKey();
            List<OzoneTrafficSample> epSamples = entry.getValue();
            OzoneEndpointSloSummary summary = buildEndpointSummary(endpoint, epSamples);
            summaries.add(summary);
            if (!summary.compliant()) {
                breachedEndpoints.add(endpoint);
                allBreachedMetrics.addAll(summary.breachedMetrics());
            }
        }

        long totalCount = samples.size();
        double overallAvailability = totalCount == 0L ? 100.0 : round2((100.0 * availableTotal) / totalCount);
        long overallP95 = computeP95(allLatencies);
        double overallErrorRate = totalCount == 0L ? 0.0 : round2((100.0 * errorTotal) / totalCount);
        double overallDq = totalCount == 0L ? 100.0 : round2((100.0 * dqValidTotal) / totalCount);
        boolean overallCompliant = breachedEndpoints.isEmpty();

        ReleaseRolloutControlRecord rollout = monitoringPort.currentRolloutState();
        if (!overallCompliant) {
            String keyPart = (evaluationIdempotencyKey == null ? Optional.<String>empty() : evaluationIdempotencyKey)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(k -> "eval:" + k)
                    .orElseGet(() -> "auto:"
                            + (rollout.releaseId() == null ? "idle" : rollout.releaseId())
                            + ":" + String.join("|", breachedEndpoints)
                            + ":" + String.join("|", allBreachedMetrics));

            boolean triggerAutoRollback = rollout.stage().isReleaseActive();
            RolloutStageState previousStage = rollout.stage();
            ReleaseRolloutControlRecord effectiveRollout = rollout;
            if (triggerAutoRollback) {
                effectiveRollout = monitoringPort.saveRolloutState(
                        "rollback:" + keyPart,
                        new ReleaseRolloutControlRecord(
                                rollout.releaseId(),
                                RolloutStageState.ROLLED_BACK,
                                false,
                                "Automatic SLO breach rollback: " + String.join(",", allBreachedMetrics),
                                clock.instant()
                        )
                );
            }

            OzoneSloAlert candidateAlert = new OzoneSloAlert(
                    "alt-" + UUID.randomUUID().toString().substring(0, 8),
                    "CRITICAL",
                    breachedEndpoints,
                    new ArrayList<>(allBreachedMetrics),
                    effectiveRollout.releaseId(),
                    triggerAutoRollback,
                    previousStage,
                    effectiveRollout.stage(),
                    effectiveRollout.featureFlagEnabled(),
                    clock.instant()
            );
            monitoringPort.appendAlertIfAbsent(keyPart, candidateAlert, maxAlerts);
        }

        return new OzoneSloEvaluationReport(
                "slo-rep-" + UUID.randomUUID().toString().substring(0, 8),
                overallCompliant,
                policy,
                totalCount,
                syntheticTotal,
                liveTotal,
                overallAvailability,
                overallP95,
                overallErrorRate,
                overallDq,
                summaries,
                monitoringPort.currentRolloutState(),
                monitoringPort.listAlerts(),
                clock.instant()
        );
    }

    private OzoneEndpointSloSummary buildEndpointSummary(String endpoint, List<OzoneTrafficSample> epSamples) {
        long total = epSamples.size();
        long syn = 0L;
        long live = 0L;
        long avail = 0L;
        long err = 0L;
        long dq = 0L;
        List<Long> latencies = new ArrayList<>(epSamples.size());
        for (OzoneTrafficSample s : epSamples) {
            if (s.trafficSource() == OzoneTrafficSource.SYNTHETIC) {
                syn++;
            } else {
                live++;
            }
            if (s.isAvailable()) {
                avail++;
            }
            if (s.isServerError()) {
                err++;
            }
            if (s.dataQualityValid()) {
                dq++;
            }
            latencies.add(s.responseTimeMs());
        }

        double availPct = round2((100.0 * avail) / total);
        long p95 = computeP95(latencies);
        double errPct = round2((100.0 * err) / total);
        double dqPct = round2((100.0 * dq) / total);

        List<String> breaches = new ArrayList<>(4);
        if (availPct < policy.minAvailabilityPct()) {
            breaches.add("AVAILABILITY");
        }
        if (p95 > policy.maxP95ResponseTimeMs()) {
            breaches.add("P95_RESPONSE_TIME");
        }
        if (errPct > policy.maxErrorRatePct()) {
            breaches.add("ERROR_RATE");
        }
        if (dqPct < policy.minDataQualityPct()) {
            breaches.add("DATA_QUALITY");
        }

        return new OzoneEndpointSloSummary(
                endpoint,
                OzoneEndpointGroup.classify(endpoint),
                total,
                syn,
                live,
                availPct,
                p95,
                errPct,
                dqPct,
                breaches.isEmpty(),
                breaches
        );
    }

    private static long computeP95(List<Long> values) {
        if (values.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int index = Math.max(0, (int) Math.ceil(0.95 * sorted.size()) - 1);
        return sorted.get(index);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private void ensureEnabled() {
        if (!enabled) {
            throw OzoneSloException.disabled("Ozone Connect service-level monitoring is disabled by configuration");
        }
    }
}
