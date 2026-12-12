package com.xbank.opf.patterns.harness.sandwich;

import java.time.Instant;

/**
 * Redacted forensic snapshot emitted whenever a memory write is denied or frozen.
 */
public record ForensicSnapshot(
        String sessionId,
        String traceId,
        String sha256Digest,
        String reason,
        double trustScore,
        Instant occurredAt
) {
}
