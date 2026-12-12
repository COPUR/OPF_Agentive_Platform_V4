package com.xbank.opf.patterns.harness.sandwich;

import com.xbank.opf.patterns.harness.PiiTokenVault;

import java.util.Objects;

/**
 * Candidate memory write submitted to {@link MemoryWriteAdmissionGate}.
 */
public record MemoryWriteRequest(
        String sessionId,
        String role,
        String rawContent,
        double confidence,
        String source,
        boolean provenanceVerified,
        boolean schemaValid,
        boolean freezeActive,
        String traceId,
        PiiTokenVault vault
) {
    public MemoryWriteRequest {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId is required");
        }
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("role is required");
        }
        Objects.requireNonNull(vault, "PiiTokenVault is required");
    }
}
