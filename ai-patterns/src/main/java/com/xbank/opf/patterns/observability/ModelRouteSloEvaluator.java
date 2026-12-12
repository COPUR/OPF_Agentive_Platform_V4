package com.xbank.opf.patterns.observability;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Evaluates per-model-route p95 latency, availability, and average cost against {@link ModelRouteSloPolicy}.
 */
public class ModelRouteSloEvaluator {

    private record Sample(long latencyMs, boolean success, BigDecimal costUsd) {}

    private final ModelRouteSloPolicy policy;
    private final Map<String, List<Sample>> samplesByRoute = new ConcurrentHashMap<>();

    public ModelRouteSloEvaluator(ModelRouteSloPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "ModelRouteSloPolicy is required");
    }

    public void record(String modelRoute, long latencyMs, boolean success, BigDecimal costUsd) {
        if (modelRoute == null || modelRoute.isBlank()) {
            throw new IllegalArgumentException("modelRoute is required");
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be >= 0");
        }
        Objects.requireNonNull(costUsd, "costUsd is required");
        samplesByRoute.computeIfAbsent(modelRoute, ignored -> new CopyOnWriteArrayList<>())
                .add(new Sample(latencyMs, success, costUsd));
    }

    public ModelRouteSloEvaluation evaluate(String modelRoute) {
        if (modelRoute == null || modelRoute.isBlank()) {
            throw new IllegalArgumentException("modelRoute is required");
        }
        List<Sample> samples = samplesByRoute.getOrDefault(modelRoute, List.of());
        if (samples.isEmpty()) {
            return new ModelRouteSloEvaluation(modelRoute, 0, 0L, 1.0d, true, List.of());
        }

        List<Long> latencies = new ArrayList<>(samples.size());
        int successCount = 0;
        BigDecimal totalCost = BigDecimal.ZERO;
        for (Sample sample : samples) {
            latencies.add(sample.latencyMs());
            if (sample.success()) {
                successCount++;
            }
            totalCost = totalCost.add(sample.costUsd());
        }
        Collections.sort(latencies);
        int p95Index = (int) Math.ceil(0.95d * latencies.size()) - 1;
        long p95Latency = latencies.get(Math.max(0, Math.min(p95Index, latencies.size() - 1)));
        double availability = (double) successCount / samples.size();
        BigDecimal avgCost = totalCost.divide(BigDecimal.valueOf(samples.size()), 6, RoundingMode.HALF_UP);

        List<String> breaches = new ArrayList<>();
        if (p95Latency > policy.maxP95LatencyMs()) {
            breaches.add("p95LatencyMs exceeded threshold: " + p95Latency + " > " + policy.maxP95LatencyMs());
        }
        if (availability < policy.minAvailabilityRatio()) {
            breaches.add("availability below threshold: " + availability + " < " + policy.minAvailabilityRatio());
        }
        if (avgCost.compareTo(policy.maxAvgCostPerCallUsd()) > 0) {
            breaches.add("avgCostPerCallUsd exceeded threshold: " + avgCost + " > " + policy.maxAvgCostPerCallUsd());
        }

        return new ModelRouteSloEvaluation(
                modelRoute,
                samples.size(),
                p95Latency,
                availability,
                breaches.isEmpty(),
                breaches
        );
    }
}
