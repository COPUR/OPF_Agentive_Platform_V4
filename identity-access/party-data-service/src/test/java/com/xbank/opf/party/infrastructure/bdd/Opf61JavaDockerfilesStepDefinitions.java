package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.JavaDockerfilePolicyException;
import com.xbank.opf.party.domain.model.JavaDockerfilePolicyReport;
import com.xbank.opf.party.domain.model.JavaDockerfilePolicyVerifier;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Executable Cucumber step definitions for {@code features/backlog/opf_61.feature} (OPF-61 / OPF-18.13).
 */
public class Opf61JavaDockerfilesStepDefinitions {

    private static final List<String> JAVA_SERVICES = List.of(
            "ai-patterns",
            "cognitive-layer",
            "mediator-layer",
            "anti-corruption-layer",
            "identity-access/party-data-service"
    );

    private List<JavaDockerfilePolicyReport> firstAudit;
    private List<JavaDockerfilePolicyReport> secondAudit;
    private String candidateDockerfile;
    private String candidateDockerignore;
    private JavaDockerfilePolicyException capturedError;

    @Given("the five OPF V4 Java microservices in repository {string}")
    public void givenFiveJavaMicroservices(String repoName) {
        assertEquals("COPUR/OPF_Agentive_Platform_V4", repoName);
        firstAudit = null;
        secondAudit = null;
        capturedError = null;
    }

    @When("the OPF-61 Java Dockerfile policy verifier audits all five services")
    public void whenVerifierAuditsAllFiveServices() throws IOException {
        firstAudit = runAudit();
    }

    @Then("every service Dockerfile uses multi-stage Java 25 LTS images pinned by SHA-256 digest with non-root USER, SIGTERM, HEALTHCHECK, and .dockerignore")
    public void thenEveryServiceDockerfileCompliant() {
        assertNotNull(firstAudit);
        assertEquals(5, firstAudit.size());
        for (JavaDockerfilePolicyReport report : firstAudit) {
            assertTrue(report.multiStage());
            assertTrue(report.java25DigestPinned());
            assertTrue(report.nonRootUser());
            assertTrue(report.sigtermConfigured());
            assertTrue(report.healthcheckConfigured());
            assertTrue(report.dockerignoreCompliant());
            assertEquals(64, report.sha256().length());
        }
    }

    @Given("a Dockerfile containing an unpinned base image tag, root USER, or embedded secret")
    public void givenNonCompliantDockerfile() {
        candidateDockerfile = "FROM eclipse-temurin:25-jre-alpine\nUSER root\nENV SECRET_KEY=hardcoded123\n";
        candidateDockerignore = "target\n";
        capturedError = null;
    }

    @When("the OPF-61 Java Dockerfile policy verifier audits the candidate Dockerfile")
    public void whenAuditsCandidateDockerfile() {
        try {
            JavaDockerfilePolicyVerifier.verify("candidate-service", candidateDockerfile, candidateDockerignore);
        } catch (JavaDockerfilePolicyException ex) {
            capturedError = ex;
        }
    }

    @Then("verification fails closed with an explicit policy error code and zero partial state is written")
    public void thenVerificationFailsClosed() {
        assertNotNull(capturedError);
        assertFalse(capturedError.errorCode().isBlank());
    }

    @When("the same OPF-61 Java Dockerfile audit runs again")
    public void whenSameAuditRunsAgain() throws IOException {
        secondAudit = runAudit();
    }

    @Then("both audit reports have identical SHA-256 fingerprints and zero duplicate files are created")
    public void thenBothAuditsIdentical() {
        assertNotNull(firstAudit);
        assertNotNull(secondAudit);
        assertEquals(firstAudit, secondAudit);
    }

    private static List<JavaDockerfilePolicyReport> runAudit() throws IOException {
        List<JavaDockerfilePolicyReport> reports = new ArrayList<>();
        for (String svc : JAVA_SERVICES) {
            String dockerfile = Files.readString(resolveRepoFile(svc + "/Dockerfile"));
            String dockerignore = Files.readString(resolveRepoFile(svc + "/.dockerignore"));
            reports.add(JavaDockerfilePolicyVerifier.verify(svc, dockerfile, dockerignore));
        }
        return reports;
    }

    private static Path resolveRepoFile(String relative) {
        Path p1 = Path.of("../../" + relative);
        if (Files.exists(p1)) {
            return p1;
        }
        return Path.of(relative);
    }
}
