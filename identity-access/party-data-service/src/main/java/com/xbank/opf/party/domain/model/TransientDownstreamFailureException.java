package com.xbank.opf.party.domain.model;

/**
 * Typed domain exception indicating a retryable transient downstream dependency failure
 * (e.g., temporary store timeout, connection reset, or upstream 503) during consent scope enforcement (OPF-145).
 */
public class TransientDownstreamFailureException extends RuntimeException {

    private final String dependencyName;

    public TransientDownstreamFailureException(String dependencyName, String message) {
        this(dependencyName, message, null);
    }

    public TransientDownstreamFailureException(String dependencyName, String message, Throwable cause) {
        super(message, cause);
        if (dependencyName == null || dependencyName.isBlank()) {
            throw new IllegalArgumentException("dependencyName is required");
        }
        this.dependencyName = dependencyName.trim();
    }

    public String dependencyName() {
        return dependencyName;
    }
}
