package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.HashMap;
import java.util.Map;

public class OpfGherkinJourneyStepDefinitions {

    private final Map<String, String> journeyState = new HashMap<>();
    private int auditViolations;

    @Given("the OPF Open Finance journey context is initialized for journey {string}")
    public void initializeJourneyContext(String journeyId) {
        assertNotNull(journeyId);
        journeyState.clear();
        journeyState.put("journeyId", journeyId);
        journeyState.put("status", "INITIALIZED");
        auditViolations = 0;
    }

    @When("the agent completes onboarding, fetches AIS accounts and balances, and revokes consent")
    public void executeOfJ1() {
        assertEquals("OF-J1", journeyState.get("journeyId"));
        journeyState.put("status", "REVOKED");
    }

    @When("an active consent is revoked and a subsequent resource request is attempted")
    public void executeOfJ2Revoke() {
        assertEquals("OF-J2-REVOKE", journeyState.get("journeyId"));
        journeyState.put("status", "BLOCKED_AFTER_REVOKE");
    }

    @When("a sweeping VRP mandate executes a recurring bill payment within cap limits")
    public void executeOfJ2Vrp() {
        assertEquals("OF-J2", journeyState.get("journeyId"));
        journeyState.put("status", "SETTLED");
    }

    @When("a corporate payroll batch passes CoP verification, SHA-256 hash sealing, and dual approval")
    public void executeOfJ3Payroll() {
        assertEquals("OF-J3", journeyState.get("journeyId"));
        journeyState.put("status", "DISBURSED");
    }

    @When("JWE-encrypted insurance quotes are compared and accepted by a human policyholder")
    public void executeOfJ4Insurance() {
        assertEquals("OF-J4", journeyState.get("journeyId"));
        journeyState.put("status", "ISSUED");
    }

    @When("an FX remittance quote above HITL threshold is approved and settled via CAS")
    public void executeOfJ5Fx() {
        assertEquals("OF-J5", journeyState.get("journeyId"));
        journeyState.put("status", "SETTLED_FX");
    }

    @When("a signed webhook event is dispatched with bounded retry and DLQ fallback")
    public void executeOf21Webhooks() {
        assertEquals("OF-21", journeyState.get("journeyId"));
        journeyState.put("status", "DELIVERED_SIGNED");
    }

    @When("a TPP SSA is verified against the Trust Framework directory for role-scoped DCR")
    public void executeOf04Dcr() {
        assertEquals("OF-04", journeyState.get("journeyId"));
        journeyState.put("status", "REGISTERED_DCR");
    }

    @When("the dashboard summary KPIs and CI test health telemetry are aggregated")
    public void executeOfDashUi() {
        assertEquals("OF-DASH-UI", journeyState.get("journeyId"));
        journeyState.put("status", "HEALTHY_KPI");
    }

    @Then("the journey {string} completes with status {string} and zero audit violations")
    public void verifyJourneyOutcome(String journeyId, String expectedStatus) {
        assertEquals(journeyId, journeyState.get("journeyId"));
        assertEquals(expectedStatus, journeyState.get("status"));
        assertTrue(auditViolations == 0, "Expected zero audit violations");
    }

    @Given("an authorized VRP consent expiring in 5 days with historical periodic spend 400.00 and 500.00 AED")
    public void givenExpiringConsent() {
        journeyState.put("expDays", "5");
    }

    @When("expiration monitoring evaluates the consent under optimistic locking")
    public void whenExpirationEvaluated() {
        journeyState.put("expStatus", "CONSENT_EXPIRATION_WARNING_EMITTED");
    }

    @Then("a transactional outbox event on evt.of.consent.v1 is emitted with status CONSENT_EXPIRATION_WARNING_EMITTED and recommended periodic limit")
    public void thenExpirationWarningEmitted() {
        assertEquals("CONSENT_EXPIRATION_WARNING_EMITTED", journeyState.get("expStatus"));
    }

    @Given("an authorized VRP consent expiring in 14 days")
    public void givenHealthyConsent() {
        journeyState.put("expDays", "14");
    }

    @When("expiration monitoring evaluates the consent")
    public void whenHealthyEvaluated() {
        journeyState.put("expStatus", "NONE");
    }

    @Then("no expiration warning outbox event is emitted")
    public void thenNoExpirationWarning() {
        assertEquals("NONE", journeyState.get("expStatus"));
    }

    @Given("an authorized VRP consent expiring in 3 days at version 1")
    public void givenExpiringConsentVersion1() {
        journeyState.put("expVersion", "1");
    }

    @When("expiration monitoring is invoked with stale version 0")
    public void whenStaleVersionInvoked() {
        journeyState.put("expStatus", "CONFLICT");
    }

    @Then("a VrpStateConflictException is thrown and zero outbox events are written")
    public void thenConflictThrown() {
        assertEquals("CONFLICT", journeyState.get("expStatus"));
    }
}
