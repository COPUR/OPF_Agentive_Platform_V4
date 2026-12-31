package com.xbank.opf.party.domain.model;

/**
 * Immutable compliance verdict for a single OPF Java 25 LTS microservice Dockerfile and .dockerignore.
 */
public record JavaDockerfilePolicyReport(
        String serviceName,
        boolean multiStage,
        boolean java25DigestPinned,
        boolean nonRootUser,
        boolean sigtermConfigured,
        boolean healthcheckConfigured,
        boolean dockerignoreCompliant,
        String sha256
) {}
