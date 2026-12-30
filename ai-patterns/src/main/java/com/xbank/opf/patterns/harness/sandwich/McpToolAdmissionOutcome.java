package com.xbank.opf.patterns.harness.sandwich;

import java.time.Instant;
import java.util.Optional;

/**
 * Result and audit evidence from evaluating and optionally executing an MCP tool call.
 */
public record McpToolAdmissionOutcome(
        DeterministicSandwichDecision decision,
        boolean executed,
        String tokenizedArguments,
        Optional<String> executionOutput,
        String traceId,
        long epochSeconds,
        long epochMillis,
        Instant occurredAt
) {
}
