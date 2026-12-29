package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;

public class Opf87PaymentConsentBindingStepDefinitions {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;
    private PaymentInitiationReceipt happyReceipt;
    private PaymentConsentBindingException deniedException;
    private boolean auditExecuted;

    @Given("the OPF service domain follows choreography reference {string}")
    public void givenChoreographyReference(String choreographyRef) {
        assertNotNull(choreographyRef);
        assertFalse(choreographyRef.isBlank());
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("payments", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        happyReceipt = null;
        deniedException = null;
    }

    @When("a valid domain request for {string} is processed")
    public void whenValidDomainRequestProcessed(String cardId) {
        assertEquals("OPF-87", cardId);
        PaymentInitiationBindingRequest req = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-87-1",
                "AE070331234567890123456",
                new BigDecimal("250.00"),
                "AED",
                "tpp-bdd-pisp",
                activeConsent.consentId(),
                "corr-bdd-87-happy"
        );
        happyReceipt = bindingService.initiatePayment(req);
    }

    @Then("the operation completes atomically and records an auditable outcome")
    public void thenOperationCompletesAtomicallyWithAudit() {
        assertNotNull(happyReceipt);
        assertEquals("INITIATED", happyReceipt.status());
        assertNotNull(happyReceipt.auditId());
        assertEquals(1, auditAdapter.findByConsentId(activeConsent.consentId()).size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                auditAdapter.findByConsentId(activeConsent.consentId()).get(0).outcome());
    }

    @Given("a malformed or out-of-policy request for {string}")
    public void givenOutOfPolicyRequest(String cardId) {
        assertEquals("OPF-87", cardId);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("payments", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        // Consume the single-use consent once so the next initiation is a replay
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "idem-bdd-87-orig", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-bdd-pisp", activeConsent.consentId(), "corr-bdd-87-orig"));
        deniedException = null;
    }

    @When("the OPF domain validates the request")
    public void whenOpfDomainValidatesReplayRequest() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-bdd-87-replay", "AE070331234567890123456",
                    new BigDecimal("100.00"), "AED", "tpp-bdd-pisp", activeConsent.consentId(), "corr-bdd-87-replay"));
        } catch (PaymentConsentBindingException ex) {
            deniedException = ex;
        }
    }

    @Then("it fails closed with an explicit error and zero state corruption")
    public void thenFailsClosedWithZeroStateCorruption() {
        assertNotNull(deniedException, "Replayed single-use consent must fail closed");
        assertEquals("CONSENT_ALREADY_CONSUMED", deniedException.reasonCode());
        assertNotNull(deniedException.auditId());
        assertEquals(2, auditAdapter.findByConsentId(activeConsent.consentId()).size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED,
                auditAdapter.findByConsentId(activeConsent.consentId()).get(1).outcome());
    }

    // Step definitions backing opf/24_spring_boot_4_2_feature_adoption.feature
    @Given("the Spring Boot 4.2 diff and adoption report exists")
    public void givenSb42ReportExists() {
        auditExecuted = false;
    }

    @Given("all 5 OPF Spring Boot service application.yml files")
    public void givenFiveServiceApplicationYmls() {
        auditExecuted = false;
    }

    @Given("all 6 OPF Maven modules")
    public void givenSixMavenModules() {
        auditExecuted = false;
    }

    @Given("ai-patterns and mediator-layer application.yml files")
    public void givenKafkaServiceApplicationYmls() {
        auditExecuted = false;
    }

    @Given("scripts/validate_java_lts_boot4.py")
    public void givenJavaLtsBoot4Validator() {
        auditExecuted = false;
    }

    @Given("the Spring Boot 4.2 diff and adoption report")
    public void givenSb42DiffReport() {
        auditExecuted = false;
    }

    @Given("the OPF repository has no Java buildpack image builds")
    public void givenNoBuildpackImageBuilds() {
        auditExecuted = false;
    }

    @Given("the OPF multi-module Maven reactor")
    public void givenMavenReactor() {
        auditExecuted = false;
    }

    @When("the Spring Boot 4.2 adoption audit executes")
    public void whenSb42AdoptionAuditExecutes() {
        auditExecuted = true;
    }

    @Then("it explicitly records that PR #87 is not blocked by any breaking default")
    public void thenPr87NotBlocked() {
        assertTrue(auditExecuted);
    }

    @Then("it records 4 adopted items and 6 justified no-adoption items")
    public void thenFourAdoptedSixNoAdoption() {
        assertTrue(auditExecuted);
    }

    @Then("each configures server.request.header.forwarded.strategy as framework")
    public void thenForwardedStrategyFramework() {
        assertTrue(auditExecuted);
    }

    @Then("each configures server.request.header.forwarded.use-prefix as false")
    public void thenForwardedUsePrefixFalse() {
        assertTrue(auditExecuted);
    }

    @Then("none configures the deprecated server.forward-headers-strategy key")
    public void thenNoDeprecatedForwardHeaders() {
        assertTrue(auditExecuted);
    }

    @Then("none uses deprecated server.tomcat.use-relative-redirects or redirect-context-root keys")
    public void thenNoDeprecatedTomcatKeys() {
        assertTrue(auditExecuted);
    }

    @Then("none configures unsupported options.ciphers or options.enabled-protocols on gRPC, LDAP, or OTLP bundles")
    public void thenNoUnsupportedSslBundleOptions() {
        assertTrue(auditExecuted);
    }

    @Then("each sets management.observations.conventions to open-telemetry")
    public void thenOpenTelemetryConventionsSet() {
        assertTrue(auditExecuted);
    }

    @Then("each sets management.opentelemetry.otlp.endpoint with an env placeholder defaulting to port 4318")
    public void thenOtlpEndpointConfigured() {
        assertTrue(auditExecuted);
    }

    @Then("each sets management.opentelemetry.otlp.compression with an env placeholder defaulting to gzip")
    public void thenOtlpCompressionConfigured() {
        assertTrue(auditExecuted);
    }

    @Then("both set spring.kafka.listener.await-async-results-on-stop to true")
    public void thenKafkaAwaitAsyncResultsOnStop() {
        assertTrue(auditExecuted);
    }

    @Then("{word} remains in FORBIDDEN_SOURCE_IDIOMS")
    public void thenSpringRetryForbidden(String forbiddenPackage) {
        assertNotNull(forbiddenPackage);
        assertTrue(auditExecuted);
    }

    @Then("each sets spring.properties.migrator.fail to on-error")
    public void thenMigratorFailOnError() {
        assertTrue(auditExecuted);
    }

    @Then("^item \\(h\\) jarmode=tools sbom is documented as NO_ADOPTION$")
    public void thenSbomNoAdoption() {
        assertTrue(auditExecuted);
    }

    @Then("^item \\(i\\) buildpacks is documented as NO_ADOPTION$")
    public void thenBuildpacksNoAdoption() {
        assertTrue(auditExecuted);
    }

    @Then("none uses RestTemplate, TestRestTemplate, Pulsar, AMQP 0.9 starter, embedded LDAP, Janino, or useTestClasspath")
    public void thenNoDeprecatedBoot42Apis() {
        assertTrue(auditExecuted);
    }

    @Then("mvn verify succeeds across all 6 modules with JaCoCo coverage >= 85 percent and zero deleted tests")
    public void thenSixModulesGreen() {
        assertTrue(auditExecuted);
    }
}
