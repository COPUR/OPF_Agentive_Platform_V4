package com.xbank.opf.patterns.harness.sandwich;

import com.xbank.opf.patterns.harness.PiiTokenVault;

import java.util.List;
import java.util.Objects;

/**
 * Request envelope for deterministic MCP tool execution admission.
 */
public record McpToolExecutionRequest(
        String toolName,
        String argumentsJson,
        List<String> requiredFields,
        boolean sideEffecting,
        double confidence,
        boolean memoryTrusted,
        String provenanceSource,
        String traceId,
        PiiTokenVault vault
) {
    public McpToolExecutionRequest {
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("toolName is required");
        }
        requiredFields = List.copyOf(requiredFields == null ? List.of() : requiredFields);
        Objects.requireNonNull(vault, "PiiTokenVault is required");
    }
}
