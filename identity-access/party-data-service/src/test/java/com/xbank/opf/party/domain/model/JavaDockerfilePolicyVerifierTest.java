package com.xbank.opf.party.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit and repository contract tests for OPF-61 (OPF-18.13) Java 25 LTS multi-stage Dockerfiles.
 */
class JavaDockerfilePolicyVerifierTest {

    private static final List<String> SERVICES = List.of(
            "ai-patterns",
            "cognitive-layer",
            "mediator-layer",
            "anti-corruption-layer",
            "identity-access/party-data-service"
    );

    @Test
    void verifiesAllFiveJavaServiceDockerfilesAndDockerignoresInRepo() throws IOException {
        for (String svc : SERVICES) {
            String df = Files.readString(resolveRepoFile(svc + "/Dockerfile"));
            String di = Files.readString(resolveRepoFile(svc + "/.dockerignore"));
            JavaDockerfilePolicyReport report = JavaDockerfilePolicyVerifier.verify(svc, df, di);
            assertEquals(svc, report.serviceName());
            assertTrue(report.multiStage());
            assertTrue(report.java25DigestPinned());
            assertTrue(report.nonRootUser());
            assertTrue(report.sigtermConfigured());
            assertTrue(report.healthcheckConfigured());
            assertTrue(report.dockerignoreCompliant());
            assertEquals(64, report.sha256().length());
        }
    }

    @Test
    void rejectsEveryPolicyViolationFailClosed() {
        String validDf = """
                FROM maven:3.9.16-eclipse-temurin-25-alpine@sha256:781f1da87cd3d142e66e47cc149c4582a652fb7f574648206d1e956170c0dc90 AS builder
                WORKDIR /workspace
                COPY pom.xml ./
                RUN mvn -B -ntp package -DskipTests
                FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS runtime
                USER 10001:10001
                STOPSIGNAL SIGTERM
                HEALTHCHECK CMD wget -qO- http://127.0.0.1:8081/actuator/health/liveness || exit 1
                ENTRYPOINT ["java", "-jar", "/app/app.jar"]
                """;
        String validDi = ".git\ntarget\n.env\n*.key\n*.pem\n";

        assertErr("EMPTY_DOCKERFILE", "", validDi);
        assertErr("EMPTY_DOCKERIGNORE", validDf, "  ");
        assertErr("MISSING_MULTI_STAGE",
                "FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89\n",
                validDi);
        assertErr("UNPINNED_BASE_IMAGE",
                validDf.replace("@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89", ""),
                validDi);
        assertErr("NON_JAVA25_BASE_IMAGE",
                validDf.replace("eclipse-temurin:25-jre-alpine", "eclipse-temurin:21-jre-alpine"),
                validDi);
        assertErr("LATEST_TAG_FORBIDDEN",
                validDf.replace("eclipse-temurin:25-jre-alpine", "eclipse-temurin:latest"),
                validDi);
        assertErr("ROOT_USER_FORBIDDEN",
                validDf.replace("USER 10001:10001", "USER root"),
                validDi);
        assertErr("MISSING_NON_ROOT_USER",
                validDf.replace("USER 10001:10001\n", ""),
                validDi);
        assertErr("MISSING_SIGTERM",
                validDf.replace("STOPSIGNAL SIGTERM\n", ""),
                validDi);
        assertErr("MISSING_HEALTHCHECK",
                validDf.replace("HEALTHCHECK CMD wget -qO- http://127.0.0.1:8081/actuator/health/liveness || exit 1\n", ""),
                validDi);
        assertErr("BUILD_TOOL_IN_ENTRYPOINT",
                validDf.replace("ENTRYPOINT [\"java\", \"-jar\", \"/app/app.jar\"]", "ENTRYPOINT [\"mvn\", \"spring-boot:run\"]"),
                validDi);
        assertErr("EMBEDDED_SECRET_DETECTED",
                validDf + "ENV DB_PASSWORD=mysecretvalue\n",
                validDi);
        assertErr("INCOMPLETE_DOCKERIGNORE",
                validDf,
                ".git\ntarget\n");

        assertThrows(IllegalStateException.class, () ->
                JavaDockerfilePolicyVerifier.digestHex("probe", "NO_SUCH_ALGO"));
    }

    private static void assertErr(String expectedCode, String df, String di) {
        JavaDockerfilePolicyException ex = assertThrows(JavaDockerfilePolicyException.class, () ->
                JavaDockerfilePolicyVerifier.verify("test-svc", df, di));
        assertEquals(expectedCode, ex.errorCode());
    }

    private static Path resolveRepoFile(String relative) {
        Path p1 = Path.of("../../" + relative);
        if (Files.exists(p1)) {
            return p1;
        }
        return Path.of(relative);
    }
}
