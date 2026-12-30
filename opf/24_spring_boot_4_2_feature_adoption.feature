@OPF-79 @UC-OPF-03 @OPF-FS-PLT-02 @OPF-F-PLT-03
Feature: Spring Boot 4.2.1 release-notes audit and feature adoption across OPF services

  Scenario: Release-notes diff report documents all 4.1.3 to 4.2.1 items and PR 87 verdict
    Given the Spring Boot 4.2 diff and adoption report exists
    When the Spring Boot 4.2 adoption audit executes
    Then it explicitly records that PR #87 is not blocked by any breaking default
    And it records 4 adopted items and 6 justified no-adoption items

  Scenario: Forwarded headers use Spring Boot 4.2 framework strategy without legacy key
    Given all 5 OPF Spring Boot service application.yml files
    When the Spring Boot 4.2 adoption audit executes
    Then each configures server.request.header.forwarded.strategy as framework
    And each configures server.request.header.forwarded.use-prefix as false
    And none configures the deprecated server.forward-headers-strategy key

  Scenario: Tomcat relative redirects default change does not break existing OPF services
    Given all 5 OPF Spring Boot service application.yml files
    When the Spring Boot 4.2 adoption audit executes
    Then none uses deprecated server.tomcat.use-relative-redirects or redirect-context-root keys

  Scenario: SSL bundle options fail-fast does not affect OPF services
    Given all 6 OPF Maven modules
    When the Spring Boot 4.2 adoption audit executes
    Then none configures unsupported options.ciphers or options.enabled-protocols on gRPC, LDAP, or OTLP bundles

  Scenario: OpenTelemetry semantic conventions are enabled across all 5 OPF services
    Given all 5 OPF Spring Boot service application.yml files
    When the Spring Boot 4.2 adoption audit executes
    Then each sets management.observations.conventions to open-telemetry

  Scenario: Common OTLP fallback endpoint and compression are configured across all 5 OPF services
    Given all 5 OPF Spring Boot service application.yml files
    When the Spring Boot 4.2 adoption audit executes
    Then each sets management.opentelemetry.otlp.endpoint with an env placeholder defaulting to port 4318
    And each sets management.opentelemetry.otlp.compression with an env placeholder defaulting to gzip

  Scenario: Kafka listeners await async results on graceful shutdown in ai-patterns and mediator-layer
    Given ai-patterns and mediator-layer application.yml files
    When the Spring Boot 4.2 adoption audit executes
    Then both set spring.kafka.listener.await-async-results-on-stop to true

  Scenario: RetryPolicySettings is not adopted and forbidden spring-retry guard remains intact
    Given scripts/validate_java_lts_boot4.py
    When the Spring Boot 4.2 adoption audit executes
    Then org.springframework.retry remains in FORBIDDEN_SOURCE_IDIOMS

  Scenario: Properties migrator fail mode is enabled across all 5 OPF services
    Given all 5 OPF Spring Boot service application.yml files
    When the Spring Boot 4.2 adoption audit executes
    Then each sets spring.properties.migrator.fail to on-error

  Scenario: SBOM jarmode tools export is recorded as no-adoption
    Given the Spring Boot 4.2 diff and adoption report
    When the Spring Boot 4.2 adoption audit executes
    Then item (h) jarmode=tools sbom is documented as NO_ADOPTION

  Scenario: Buildpack Ubuntu Resolute builder changes are recorded as no-adoption
    Given the OPF repository has no Java buildpack image builds
    When the Spring Boot 4.2 adoption audit executes
    Then item (i) buildpacks is documented as NO_ADOPTION

  Scenario: Remaining 4.2 deprecations and removals have zero usage in OPF
    Given all 6 OPF Maven modules
    When the Spring Boot 4.2 adoption audit executes
    Then none uses RestTemplate, TestRestTemplate, Pulsar, AMQP 0.9 starter, embedded LDAP, Janino, or useTestClasspath

  Scenario: All 6 OPF Maven modules stay green on Java 25 LTS with coverage at least 85 percent
    Given the OPF multi-module Maven reactor
    When the Spring Boot 4.2 adoption audit executes
    Then mvn verify succeeds across all 6 modules with JaCoCo coverage >= 85 percent and zero deleted tests
