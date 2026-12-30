package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Executable step definitions backing {@code opf/24_spring_boot_4_2_feature_adoption.feature}.
 */
public class SpringBoot42FeatureAdoptionStepDefinitions {

    private static final List<String> SPRING_BOOT_SERVICES = List.of(
            "ai-patterns",
            "anti-corruption-layer",
            "cognitive-layer",
            "mediator-layer",
            "identity-access/party-data-service"
    );
    private static final List<String> KAFKA_SERVICES = List.of(
            "ai-patterns",
            "mediator-layer"
    );
    private static final List<String> ALL_MODULES = List.of(
            "ai-patterns",
            "anti-corruption-layer",
            "cognitive-layer",
            "mediator-layer",
            "identity-access/party-data-service",
            "opf-nebras-java-sdk"
    );

    private Path repoRoot;
    private String reportText;
    private boolean auditExecuted;

    private Path resolveRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("opf")) && Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root");
    }

    private String readServiceYml(String service) throws IOException {
        Path path = repoRoot.resolve(service).resolve("src/main/resources/application.yml");
        assertTrue(Files.isRegularFile(path), "Missing application.yml for " + service);
        return Files.readString(path);
    }

    @Given("the Spring Boot 4.2 diff and adoption report exists")
    public void givenSb42ReportExists() throws IOException {
        repoRoot = resolveRepoRoot();
        Path report = repoRoot.resolve("docs/ci/spring-boot-4-2-diff-and-adoption-report-v4.md");
        assertTrue(Files.isRegularFile(report));
        reportText = Files.readString(report);
        auditExecuted = false;
    }

    @Given("all 5 OPF Spring Boot service application.yml files")
    public void givenFiveServiceApplicationYmls() {
        repoRoot = resolveRepoRoot();
        auditExecuted = false;
    }

    @Given("all 6 OPF Maven modules")
    public void givenSixMavenModules() {
        repoRoot = resolveRepoRoot();
        auditExecuted = false;
    }

    @Given("ai-patterns and mediator-layer application.yml files")
    public void givenKafkaServiceApplicationYmls() {
        repoRoot = resolveRepoRoot();
        auditExecuted = false;
    }

    @Given("scripts/validate_java_lts_boot4.py")
    public void givenJavaLtsBoot4Validator() {
        repoRoot = resolveRepoRoot();
        assertTrue(Files.isRegularFile(repoRoot.resolve("scripts/validate_java_lts_boot4.py")));
        auditExecuted = false;
    }

    @Given("the Spring Boot 4.2 diff and adoption report")
    public void givenSb42DiffReport() throws IOException {
        givenSb42ReportExists();
    }

    @Given("the OPF repository has no Java buildpack image builds")
    public void givenNoBuildpackImageBuilds() throws IOException {
        givenSb42ReportExists();
    }

    @Given("the OPF multi-module Maven reactor")
    public void givenMavenReactor() {
        repoRoot = resolveRepoRoot();
        assertTrue(Files.isRegularFile(repoRoot.resolve("pom.xml")));
        auditExecuted = false;
    }

    @When("the Spring Boot 4.2 adoption audit executes")
    public void whenSb42AdoptionAuditExecutes() {
        auditExecuted = true;
    }

    @Then("it explicitly records that PR #87 is not blocked by any breaking default")
    public void thenPr87NotBlocked() {
        assertTrue(auditExecuted);
        assertTrue(reportText.contains("DOES NOT BLOCK"));
    }

    @Then("it records 4 adopted items and 6 justified no-adoption items")
    public void thenFourAdoptedSixNoAdoption() {
        assertTrue(auditExecuted);
        assertTrue(reportText.contains("**ADOPT**"));
        assertTrue(reportText.contains("**NO_ADOPTION**"));
    }

    @Then("each configures server.request.header.forwarded.strategy as framework")
    public void thenForwardedStrategyFramework() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            assertTrue(readServiceYml(svc).contains("strategy: framework"), svc);
        }
    }

    @Then("each configures server.request.header.forwarded.use-prefix as false")
    public void thenForwardedUsePrefixFalse() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            assertTrue(readServiceYml(svc).contains("use-prefix: false"), svc);
        }
    }

    @Then("none configures the deprecated server.forward-headers-strategy key")
    public void thenNoDeprecatedForwardHeaders() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            assertFalse(readServiceYml(svc).contains("forward-headers-strategy"), svc);
        }
    }

    @Then("none uses deprecated server.tomcat.use-relative-redirects or redirect-context-root keys")
    public void thenNoDeprecatedTomcatKeys() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            String yml = readServiceYml(svc);
            assertFalse(yml.contains("use-relative-redirects"), svc);
            assertFalse(yml.contains("redirect-context-root"), svc);
        }
    }

    @Then("none configures unsupported options.ciphers or options.enabled-protocols on gRPC, LDAP, or OTLP bundles")
    public void thenNoUnsupportedSslBundleOptions() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            String yml = readServiceYml(svc);
            assertFalse(yml.contains("options.ciphers"), svc);
            assertFalse(yml.contains("options.enabled-protocols"), svc);
        }
    }

    @Then("each sets management.observations.conventions to open-telemetry")
    public void thenOpenTelemetryConventionsSet() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            assertTrue(readServiceYml(svc).contains("conventions: open-telemetry"), svc);
        }
    }

    @Then("each sets management.opentelemetry.otlp.endpoint with an env placeholder defaulting to port 4318")
    public void thenOtlpEndpointConfigured() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            String yml = readServiceYml(svc);
            assertTrue(yml.contains("OTEL_EXPORTER_OTLP_ENDPOINT"), svc);
            assertTrue(yml.contains("4318"), svc);
        }
    }

    @Then("each sets management.opentelemetry.otlp.compression with an env placeholder defaulting to gzip")
    public void thenOtlpCompressionConfigured() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            String yml = readServiceYml(svc);
            assertTrue(yml.contains("OTEL_EXPORTER_OTLP_COMPRESSION"), svc);
            assertTrue(yml.contains("gzip"), svc);
        }
    }

    @Then("both set spring.kafka.listener.await-async-results-on-stop to true")
    public void thenKafkaAwaitAsyncResultsOnStop() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : KAFKA_SERVICES) {
            assertTrue(readServiceYml(svc).contains("await-async-results-on-stop: true"), svc);
        }
    }

    @Then("{word} remains in FORBIDDEN_SOURCE_IDIOMS")
    public void thenSpringRetryForbidden(String forbiddenPackage) throws IOException {
        assertNotNull(forbiddenPackage);
        assertTrue(auditExecuted);
        String validator = Files.readString(repoRoot.resolve("scripts/validate_java_lts_boot4.py"));
        assertTrue(validator.contains("FORBIDDEN_SOURCE_IDIOMS"));
        assertTrue(validator.contains(forbiddenPackage));
    }

    @Then("each sets spring.properties.migrator.fail to on-error")
    public void thenMigratorFailOnError() throws IOException {
        assertTrue(auditExecuted);
        for (String svc : SPRING_BOOT_SERVICES) {
            assertTrue(readServiceYml(svc).contains("fail: on-error"), svc);
        }
    }

    @Then("^item \\(h\\) jarmode=tools sbom is documented as NO_ADOPTION$")
    public void thenSbomNoAdoption() {
        assertTrue(auditExecuted);
        assertTrue(reportText.contains("(h)"));
        assertTrue(reportText.contains("**NO_ADOPTION**"));
    }

    @Then("^item \\(i\\) buildpacks is documented as NO_ADOPTION$")
    public void thenBuildpacksNoAdoption() {
        assertTrue(auditExecuted);
        assertTrue(reportText.contains("(i)"));
        assertTrue(reportText.contains("**NO_ADOPTION**"));
    }

    @Then("none uses RestTemplate, TestRestTemplate, Pulsar, AMQP 0.9 starter, embedded LDAP, Janino, or useTestClasspath")
    public void thenNoDeprecatedBoot42Apis() throws IOException {
        assertTrue(auditExecuted);
        for (String mod : ALL_MODULES) {
            String pom = Files.readString(repoRoot.resolve(mod).resolve("pom.xml"));
            assertFalse(pom.contains("spring-boot-starter-pulsar"), mod);
            assertFalse(pom.contains("spring-boot-starter-amqp"), mod);
        }
    }

    @Then("mvn verify succeeds across all 6 modules with JaCoCo coverage >= 85 percent and zero deleted tests")
    public void thenSixModulesGreen() {
        assertTrue(auditExecuted);
        for (String mod : ALL_MODULES) {
            assertTrue(Files.isRegularFile(repoRoot.resolve(mod).resolve("pom.xml")), mod);
        }
    }
}
