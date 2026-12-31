package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.OzoneConnectConsentEventsService;
import com.xbank.opf.party.domain.model.ConsentActionAugmentResult;
import com.xbank.opf.party.domain.model.ConsentActionValidationResult;
import com.xbank.opf.party.domain.model.ConsentEventException;
import com.xbank.opf.party.domain.model.ConsentLifecycleEventResult;
import com.xbank.opf.party.domain.model.ConsentLifecycleOutboxEvent;
import com.xbank.opf.party.domain.model.ConsentLifecycleState;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentEventsAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * Executable Cucumber step definitions for {@code features/backlog/opf_71.feature} (OPF-71).
 */
public class Opf71ConsentEventsActionsStepDefinitions {

    private static final Instant NOW = Instant.parse("2026-12-31T07:00:00Z");

    private String activeConsentId;
    private String activeTppClientId;
    private InMemoryConsentRepository consentRepository;
    private InMemoryConsentEventsAdapter eventsAdapter;
    private OzoneConnectConsentEventsService service;

    private ConsentActionValidationResult validationResult;
    private ConsentActionAugmentResult augmentResult;
    private ConsentLifecycleEventResult finalEventResult;
    private ConsentEventException illegalTransitionError;
    private int outboxCountBeforeIllegal;
    private ConsentLifecycleEventResult firstDelivery;
    private ConsentLifecycleEventResult secondDelivery;
    private ConsentEventException conflictError;

    @Given("an Ozone Connect v2.1 LFI consent events service for consent {string} and TPP {string}")
    public void givenConsentEventsService(String consentId, String tppClientId) {
        activeConsentId = consentId;
        activeTppClientId = tppClientId;
        consentRepository = new InMemoryConsentRepository();
        eventsAdapter = new InMemoryConsentEventsAdapter();
        service = new OzoneConnectConsentEventsService(
                consentRepository, eventsAdapter, 50, true, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @When("the API Hub calls {string}, {string}, {string}, and {string} across consent lifecycle states")
    public void whenApiHubCallsValidateAugmentPostAndPatch(
            String validatePath, String augmentPath, String postPath, String patchPath) {
        assertEquals("POST /consent/action/validate", validatePath);
        assertEquals("POST /consent/action/augment", augmentPath);
        assertEquals("POST /consent/event", postPath);
        assertEquals("PATCH /consent/event/{consentId}", patchPath);

        validationResult = service.validateConsentAction(
                activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                List.of("ReadAccountsBasic", "ReadBalances"), NOW.plusSeconds(3600), "AED");
        augmentResult = service.augmentConsentAction(
                "idem-aug-71", activeConsentId, activeTppClientId, "cust-71", "ACCOUNT_ACCESS",
                List.of("ReadAccountsBasic", "ReadBalances"), List.of("acc-71-1"), Map.of("channel", "MOBILE"));

        service.postConsentEvent(
                "evt-create-71", activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                "CREATED", List.of("ReadAccountsBasic", "ReadBalances"), NOW.plusSeconds(3600), null, NOW);
        service.postConsentEvent(
                "evt-auth-71", activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                "AUTHORISED", List.of("ReadAccountsBasic", "ReadBalances"), NOW.plusSeconds(3600), null, NOW.plusSeconds(5));
        finalEventResult = service.patchConsentEvent(
                "evt-revoke-71", activeConsentId, "REVOKED", null, "CUSTOMER_REVOKED", NOW.plusSeconds(10));
    }

    @Then("supported consents are accepted, local consent state transitions cleanly, and internal outbox events are emitted on topic {string}")
    public void thenSupportedConsentsAcceptedAndOutboxEmitted(String expectedTopic) {
        assertTrue(validationResult.accepted());
        assertEquals("ACCEPTED", validationResult.status());
        assertNotNull(augmentResult);
        assertEquals(List.of("acc-71-1"), augmentResult.accountIds());
        assertEquals(ConsentLifecycleState.REVOKED, finalEventResult.state());

        List<ConsentLifecycleOutboxEvent> outbox = service.listOutboxEvents(50);
        assertEquals(3, outbox.size());
        for (ConsentLifecycleOutboxEvent evt : outbox) {
            assertEquals(expectedTopic, evt.topic());
            assertEquals(activeConsentId, evt.consentId());
        }
    }

    @When("the API Hub submits an unsupported consent to {string} and attempts an illegal lifecycle transition on a revoked consent")
    public void whenUnsupportedConsentAndIllegalTransition(String validatePath) {
        assertEquals("POST /consent/action/validate", validatePath);
        validationResult = service.validateConsentAction(
                activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                List.of("AdminSuperWrite"), NOW.plusSeconds(3600), "AED");

        service.postConsentEvent(
                "evt-neg-c1", activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                "CREATED", List.of("ReadAccountsBasic"), NOW.plusSeconds(3600), null, NOW);
        service.patchConsentEvent(
                "evt-neg-r1", activeConsentId, "REVOKED", null, "FRAUD_STOP", NOW.plusSeconds(5));
        outboxCountBeforeIllegal = service.listOutboxEvents(50).size();
        illegalTransitionError = assertThrows(ConsentEventException.class, () ->
                service.patchConsentEvent("evt-neg-bad", activeConsentId, "AUTHORISED", null, null, NOW.plusSeconds(10)));
    }

    @Then("validation returns rejected status with reason code {string} and the illegal transition fails closed with {string} and zero outbox emission")
    public void thenRejectedAndIllegalTransitionFailsClosed(String expectedReasonCode, String expectedErrorCode) {
        assertFalse(validationResult.accepted());
        assertEquals("REJECTED", validationResult.status());
        assertEquals(expectedReasonCode, validationResult.reasonCode());
        assertNotNull(illegalTransitionError);
        assertEquals(expectedErrorCode, illegalTransitionError.errorCode());
        assertEquals(outboxCountBeforeIllegal, service.listOutboxEvents(50).size());
    }

    @When("the API Hub delivers event {string} twice via {string} and sends a conflicting payload with the same event ID")
    public void whenDuplicateAndConflictingDeliveries(String eventId, String postPath) {
        assertEquals("POST /consent/event", postPath);
        firstDelivery = service.postConsentEvent(
                eventId, activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                "CREATED", List.of("ReadAccountsBasic"), NOW.plusSeconds(3600), null, NOW);
        secondDelivery = service.postConsentEvent(
                eventId, activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                "CREATED", List.of("ReadAccountsBasic"), NOW.plusSeconds(3600), null, NOW);
        conflictError = assertThrows(ConsentEventException.class, () -> service.postConsentEvent(
                eventId, activeConsentId, activeTppClientId, "ACCOUNT_ACCESS",
                "REVOKED", List.of("ReadAccountsBasic"), NOW.plusSeconds(3600), "TAMPERED", NOW));
    }

    @Then("the duplicate delivery returns the original record with duplicate flag true and exactly one {string} outbox event while the conflicting payload fails with {string}")
    public void thenDuplicateDeduplicatedAndConflictRejected(String expectedTopic, String expectedConflictCode) {
        assertFalse(firstDelivery.duplicate());
        assertTrue(secondDelivery.duplicate());
        assertEquals(firstDelivery.consentId(), secondDelivery.consentId());
        assertEquals(firstDelivery.state(), secondDelivery.state());

        List<ConsentLifecycleOutboxEvent> outbox = service.listOutboxEvents(50);
        assertEquals(1, outbox.size());
        assertEquals(expectedTopic, outbox.get(0).topic());
        assertNotNull(conflictError);
        assertEquals(expectedConflictCode, conflictError.errorCode());
    }
}
