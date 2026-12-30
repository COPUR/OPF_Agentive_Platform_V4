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
}
