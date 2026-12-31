@OPF-61 @UC-OPF-01 @OPF-FS-PLT-01 @OPF-F-61 @kaneo-backlog @mvp3
Feature: [OPF-18.13] (Optional) Java service Dockerfiles (pinned latest-LTS JDK digest)
  As the OPF platform owner deploying Java 25 LTS Spring Boot microservices
  I want multi-stage Dockerfiles pinned to immutable Java 25 LTS digests with non-root execution, .dockerignore, and env-only config
  So that every Java microservice image builds reproducibly, passes Trivy with zero critical findings, and boots cleanly under Docker Compose

  @happy
  Scenario: All five Java microservices ship multi-stage digest-pinned Java 25 LTS non-root Dockerfiles and .dockerignore
    Given the five OPF V4 Java microservices in repository "COPUR/OPF_Agentive_Platform_V4"
    When the OPF-61 Java Dockerfile policy verifier audits all five services
    Then every service Dockerfile uses multi-stage Java 25 LTS images pinned by SHA-256 digest with non-root USER, SIGTERM, HEALTHCHECK, and .dockerignore

  @negative
  Scenario: Unpinned tags, root user, missing multi-stage, or embedded secrets in a Dockerfile fail closed
    Given a Dockerfile containing an unpinned base image tag, root USER, or embedded secret
    When the OPF-61 Java Dockerfile policy verifier audits the candidate Dockerfile
    Then verification fails closed with an explicit policy error code and zero partial state is written

  @idempotency
  Scenario: Re-running the OPF-61 Java Dockerfile policy audit produces identical deterministic digests with zero duplicate artifacts
    Given the five OPF V4 Java microservices in repository "COPUR/OPF_Agentive_Platform_V4"
    When the OPF-61 Java Dockerfile policy verifier audits all five services
    And the same OPF-61 Java Dockerfile audit runs again
    Then both audit reports have identical SHA-256 fingerprints and zero duplicate files are created
