package com.xbank.opf.party.domain.model;

/**
 * Domain exception raised fail-closed when a Java microservice Dockerfile or .dockerignore violates OPF-61 policy.
 */
public final class JavaDockerfilePolicyException extends RuntimeException {

    private final String errorCode;

    public JavaDockerfilePolicyException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
