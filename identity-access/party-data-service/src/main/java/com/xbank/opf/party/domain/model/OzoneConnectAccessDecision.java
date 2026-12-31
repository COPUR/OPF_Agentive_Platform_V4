package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable decision emitted when an Ozone Connect request passes or is evaluated against
 * the mandatory API Hub egress IP allowlist and defence-in-depth identity checks (OPF-141).
 */
public record OzoneConnectAccessDecision(
        boolean allowed,
        String reasonCode,
        OzoneConnectEnvironment environment,
        String realSourceIp,
        boolean forwardedHeaderIgnored,
        String auditId,
        long auditSequence,
        String auditHash,
        Instant evaluatedAt
) {
    public OzoneConnectAccessDecision {
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(environment, "environment is required");
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(auditHash, "auditHash is required");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt is required");
    }
}
