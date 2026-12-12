package com.xbank.opf.patterns.harness.sandwich;

import java.time.Instant;
import java.util.Optional;

/**
 * Admission result for a persistent memory write evaluation.
 */
public record MemoryAdmissionOutcome(
        DeterministicSandwichDecision decision,
        boolean admitted,
        String sanitizedContent,
        double trustScore,
        Optional<ForensicSnapshot> forensicSnapshot,
        String traceId,
        long epochSeconds,
        long epochMillis,
        Instant occurredAt
) {
}
