package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.OzoneConnectCaapService;
import com.xbank.opf.party.domain.model.CaapAugmentedConsent;
import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapConsentValidationResult;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapDecryptedPiiResult;
import com.xbank.opf.party.domain.model.CaapException;
import com.xbank.opf.party.domain.model.CaapOperationStatus;
import com.xbank.opf.party.domain.model.CaapRegistration;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryCaapRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmCaapPiiCipherAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Executable Cucumber step definitions for {@code features/backlog/opf_70.feature} (OPF-70).
 */
public class Opf70CaapOperationsStepDefinitions {

    private MutableClock clock;
    private InMemoryConsentRepository consentRepository;
    private InMemoryCaapRepositoryAdapter caapRepository;
    private AesGcmCaapPiiCipherAdapter piiCipher;
    private OzoneConnectCaapService caapService;

    private CaapConsentValidationResult validationResult;
    private CaapRegistration deregisteredResult;
    private CaapException expiredChallengeError;
    private CaapException failedChallengeError;
    private CaapException validationFailureError;
    private CaapRegistration firstReplayRegistration;
    private CaapRegistration secondReplayRegistration;
    private CaapException conflictReplayError;

    @Given("a CAAP-adopting LFI context for customer {string} and consent {string} with accounts and policies")
    public void givenCaapAdoptingLfiContext(String customerId, String consentId) {
        clock = new MutableClock(Instant.parse("2026-12-31T02:00:00Z"));
        consentRepository = new InMemoryConsentRepository();
        caapRepository = new InMemoryCaapRepositoryAdapter();
        piiCipher = new AesGcmCaapPiiCipherAdapter();
        caapService = new OzoneConnectCaapService(consentRepository, caapRepository, piiCipher, 50, 300L, true, clock);

        consentRepository.save(Consent.create(
                consentId,
                ConsentScope.parseRequired("accounts balances insurance"),
                clock.instant(),
                Duration.ofMinutes(30)
        ));
        caapRepository.saveHolding(new CaapCustomerHolding(
                "acc-" + customerId, customerId, "ACCOUNT", "Current Account", "AED", "ACTIVE"));
        caapRepository.saveHolding(new CaapCustomerHolding(
                "pol-" + customerId, customerId, "POLICY", "Comprehensive Motor Policy", "AED", "ACTIVE"));
    }

    @When("CAAP registers customer {string}, decrypts JWE PII, lists holdings, augments consent {string}, and completes the user challenge")
    public void whenCaapExecutesFullLifecycle(String customerId, String consentId) {
        CaapRegistration initReg = caapService.initialiseRegistration(
                "idem-reg-init-" + customerId, customerId, "lfi-xbank-01", "UAE_PASS");
        assertEquals(CaapOperationStatus.INITIATED, initReg.status());

        CaapRegistration activeReg = caapService.completeRegistration(
                "idem-reg-comp-" + customerId, initReg.registrationId(), "uaepass-assurance-" + customerId);
        assertEquals(CaapOperationStatus.ACTIVE, activeReg.status());

        String encryptedPii = piiCipher.encryptPiiPayload("{\"nationalIdVerified\":true,\"customerId\":\"" + customerId + "\"}");
        CaapDecryptedPiiResult decrypted = caapService.decryptPii(encryptedPii, "IDENTITY_VERIFICATION");
        assertTrue(decrypted.decryptedPayload().contains(customerId));

        List<CaapCustomerHolding> holdings = caapService.listCustomerHoldings(customerId, 10);
        assertEquals(2, holdings.size());

        CaapAugmentedConsent augmented = caapService.augmentConsent(
                "idem-aug-" + consentId,
                consentId,
                customerId,
                List.of("acc-" + customerId),
                List.of("pol-" + customerId)
        );
        assertEquals(consentId, augmented.consentId());

        CaapChallenge challenge = caapService.initialiseChallenge(
                "idem-chal-init-" + consentId, consentId, customerId, "UAE_PASS_PUSH");
        CaapChallenge queried = caapService.queryChallenge(challenge.challengeId());
        assertEquals(CaapOperationStatus.INITIATED, queried.status());

        CaapChallenge completed = caapService.completeChallenge(
                "idem-chal-comp-" + consentId, challenge.challengeId(), "VERIFIED", "assertion-ok-01");
        assertEquals(CaapOperationStatus.VERIFIED, completed.status());

        validationResult = caapService.validateConsent(consentId, customerId);

        deregisteredResult = caapService.deregister(
                "idem-dereg-" + customerId, activeReg.registrationId(), "CUSTOMER_OPT_OUT");
    }

    @Then("consent {string} validates as {string} with the selected accounts and policies and deregistration succeeds cleanly")
    public void thenConsentValidatesAndDeregistersCleanly(String consentId, String expectedStatus) {
        assertNotNull(validationResult);
        assertTrue(validationResult.valid());
        assertEquals(consentId, validationResult.consentId());
        assertEquals(expectedStatus, validationResult.consentStatus());
        assertEquals(1, validationResult.selectedAccountIds().size());
        assertEquals(1, validationResult.selectedPolicyIds().size());
        assertNotNull(deregisteredResult);
        assertEquals(CaapOperationStatus.DEREGISTERED, deregisteredResult.status());
    }

    @When("CAAP initialises a user challenge for consent {string} that expires or fails verification")
    public void whenChallengeExpiresOrFails(String consentId) {
        String customerId = "cust-caap-02";
        CaapRegistration reg = caapService.initialiseRegistration(
                "idem-reg-02", customerId, "lfi-xbank-01", "BIOMETRIC");
        caapService.completeRegistration("idem-reg-comp-02", reg.registrationId(), "bio-ref-02");
        caapService.augmentConsent("idem-aug-02", consentId, customerId, List.of("acc-" + customerId), List.of());

        CaapChallenge failedCandidate = caapService.initialiseChallenge(
                "idem-chal-fail-02", consentId, customerId, "BIOMETRIC_FIDO2");
        failedChallengeError = assertThrows(CaapException.class, () ->
                caapService.completeChallenge("idem-chal-fail-comp-02", failedCandidate.challengeId(), "FAILED", ""));

        CaapChallenge expiringCandidate = caapService.initialiseChallenge(
                "idem-chal-exp-02", consentId, customerId, "UAE_PASS_PUSH");
        clock.advance(Duration.ofSeconds(305));
        expiredChallengeError = assertThrows(CaapException.class, () ->
                caapService.completeChallenge("idem-chal-exp-comp-02", expiringCandidate.challengeId(), "VERIFIED", "late-assertion"));

        validationFailureError = assertThrows(CaapException.class, () ->
                caapService.validateConsent(consentId, customerId));
    }

    @Then("CAAP challenge completion and consent validation fail closed with explicit CAAP error codes and consent {string} stays {string}")
    public void thenChallengeAndValidationFailClosed(String consentId, String expectedConsentStatus) {
        assertNotNull(failedChallengeError);
        assertEquals("CAAP_CHALLENGE_FAILED", failedChallengeError.errorCode());
        assertNotNull(expiredChallengeError);
        assertEquals("CAAP_CHALLENGE_EXPIRED", expiredChallengeError.errorCode());
        assertNotNull(validationFailureError);
        assertEquals("CAAP_CONSENT_NOT_AUTHORISED", validationFailureError.errorCode());
        Consent stored = consentRepository.findById(consentId).orElseThrow();
        assertEquals(expectedConsentStatus, stored.status().apiValue());
    }

    @When("CAAP replays registration initialise with Idempotency-Key {string} and tests a conflicting payload on the same key")
    public void whenCaapReplaysRegistrationInitialise(String idempotencyKey) {
        firstReplayRegistration = caapService.initialiseRegistration(
                idempotencyKey, "cust-caap-03", "lfi-xbank-01", "UAE_PASS");
        secondReplayRegistration = caapService.initialiseRegistration(
                idempotencyKey, "cust-caap-03", "lfi-xbank-01", "UAE_PASS");
        conflictReplayError = assertThrows(CaapException.class, () ->
                caapService.initialiseRegistration(idempotencyKey, "cust-caap-03", "lfi-xbank-01", "BIOMETRIC"));
    }

    @Then("the identical replay returns the original registration ID with zero duplicate records and the conflicting replay is rejected with error code {string}")
    public void thenReplayIsIdempotentAndConflictRejected(String expectedErrorCode) {
        assertEquals(firstReplayRegistration.registrationId(), secondReplayRegistration.registrationId());
        assertEquals(1, caapRepository.countRegistrations());
        assertNotNull(conflictReplayError);
        assertEquals(expectedErrorCode, conflictReplayError.errorCode());
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
