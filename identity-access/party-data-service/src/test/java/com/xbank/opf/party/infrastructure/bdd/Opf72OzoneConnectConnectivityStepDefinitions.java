package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.OzoneConnectConnectivityService;
import com.xbank.opf.party.domain.model.OzoneConnectConnectivityException;
import com.xbank.opf.party.domain.model.OzoneConnectEchoCertResponse;
import com.xbank.opf.party.domain.model.OzoneConnectHelloResponse;
import com.xbank.opf.party.domain.model.PresentedCertificateMetadata;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * Executable Cucumber step definitions for {@code features/backlog/opf_72.feature} (OPF-72).
 */
public class Opf72OzoneConnectConnectivityStepDefinitions {

    private static final Instant NOW = Instant.parse("2026-12-31T09:30:00Z");

    private long policyMs;
    private OzoneConnectConnectivityService service;
    private PresentedCertificateMetadata certificate;

    private OzoneConnectHelloResponse hello1;
    private OzoneConnectHelloResponse hello2;
    private OzoneConnectHelloResponse helloMtls1;
    private OzoneConnectHelloResponse helloMtls2;
    private OzoneConnectEchoCertResponse echoCert1;
    private OzoneConnectEchoCertResponse echoCert2;
    private long elapsedMs;
    private OzoneConnectConnectivityException helloMtlsError;
    private OzoneConnectConnectivityException echoCertError;

    @Given("an Ozone Connect v2.1 LFI connectivity service with response-time policy {long} ms and a valid mTLS client certificate")
    public void givenConnectivityServiceWithValidCert(long responseTimePolicyMs) {
        policyMs = responseTimePolicyMs;
        service = new OzoneConnectConnectivityService("party-data-service", policyMs, true, Clock.fixed(NOW, ZoneOffset.UTC));
        certificate = new PresentedCertificateMetadata(
                "dGhpcy1pcy1hLXZhbGlkLWJhc2U2NHVybC10aHVtYnByaW50LTAx",
                "X-Forwarded-Client-Cert",
                "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
                "CN=nebras-api-hub,O=Nebras Open Finance,C=AE",
                "CN=Nebras Trust Root CA,C=AE",
                "720001",
                NOW.minusSeconds(86400),
                NOW.plusSeconds(86400)
        );
    }

    @When("the API Hub calls {string}, {string}, and {string} over mTLS")
    public void whenApiHubCallsAllThreeEndpoints(String helloPath, String mtlsPath, String echoPath) {
        assertEquals("GET /hello", helloPath);
        assertEquals("GET /hello-mtls", mtlsPath);
        assertEquals("GET /echo-cert", echoPath);
        long start = System.currentTimeMillis();
        hello1 = service.hello();
        helloMtls1 = service.helloMtls(certificate);
        echoCert1 = service.echoCertificate(certificate);
        elapsedMs = System.currentTimeMillis() - start;
    }

    @Then("all three endpoints answer within the response-time policy and echo sanitized certificate metadata with zero secrets exposed")
    public void thenAllThreeAnswerWithinPolicyAndNoSecrets() {
        assertTrue(elapsedMs <= policyMs, "Exceeded response-time policy: " + elapsedMs + "ms");
        assertEquals("UP", hello1.status());
        assertFalse(hello1.mtlsVerified());
        assertEquals("UP", helloMtls1.status());
        assertTrue(helloMtls1.mtlsVerified());
        assertTrue(echoCert1.verified());
        assertEquals(certificate.thumbprintX5tS256(), echoCert1.thumbprintX5tS256());
        assertFalse(echoCert1.toString().contains("PRIVATE KEY"));
        assertFalse(echoCert1.toString().contains("Bearer "));
    }

    @Given("an Ozone Connect v2.1 LFI connectivity service with response-time policy {long} ms and a missing or invalid client certificate")
    public void givenConnectivityServiceWithMissingCert(long responseTimePolicyMs) {
        policyMs = responseTimePolicyMs;
        service = new OzoneConnectConnectivityService("party-data-service", policyMs, true, Clock.fixed(NOW, ZoneOffset.UTC));
        certificate = null;
    }

    @When("the client calls {string} and {string} without a valid certificate")
    public void whenClientCallsWithoutValidCert(String mtlsPath, String echoPath) {
        assertEquals("GET /hello-mtls", mtlsPath);
        assertEquals("GET /echo-cert", echoPath);
        helloMtlsError = assertThrows(OzoneConnectConnectivityException.class, () -> service.helloMtls(certificate));
        echoCertError = assertThrows(OzoneConnectConnectivityException.class, () -> service.echoCertificate(certificate));
    }

    @Then("both calls are refused fail-closed with explicit error code {string} and zero partial state is written")
    public void thenBothRefusedFailClosed(String expectedCode) {
        assertNotNull(helloMtlsError);
        assertEquals(expectedCode, helloMtlsError.errorCode());
        assertNotNull(echoCertError);
        assertEquals(expectedCode, echoCertError.errorCode());
    }

    @When("the API Hub repeats {string}, {string}, and {string} twice with the same client certificate")
    public void whenApiHubRepeatsTwice(String helloPath, String mtlsPath, String echoPath) {
        assertEquals("GET /hello", helloPath);
        assertEquals("GET /hello-mtls", mtlsPath);
        assertEquals("GET /echo-cert", echoPath);
        hello1 = service.hello();
        hello2 = service.hello();
        helloMtls1 = service.helloMtls(certificate);
        helloMtls2 = service.helloMtls(certificate);
        echoCert1 = service.echoCertificate(certificate);
        echoCert2 = service.echoCertificate(certificate);
    }

    @Then("both responses are identical across all three endpoints with zero duplicate state created")
    public void thenResponsesIdentical() {
        assertEquals(hello1, hello2);
        assertEquals(helloMtls1, helloMtls2);
        assertEquals(echoCert1, echoCert2);
    }
}
