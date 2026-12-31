package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapConsentValidationResult;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapException;
import com.xbank.opf.party.domain.model.CaapOperationStatus;
import com.xbank.opf.party.domain.model.CaapRegistration;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryCaapRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmCaapPiiCipherAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OzoneConnectCaapServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T02:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private InMemoryCaapRepositoryAdapter caapRepository;
    private AesGcmCaapPiiCipherAdapter piiCipher;
    private OzoneConnectCaapService service;

    @BeforeEach
    void setUp() {
        consentRepository = new InMemoryConsentRepository();
        caapRepository = new InMemoryCaapRepositoryAdapter();
        piiCipher = new AesGcmCaapPiiCipherAdapter();
        service = new OzoneConnectCaapService(
                consentRepository,
                caapRepository,
                piiCipher,
                3,
                120L,
                true,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        consentRepository.save(Consent.create(
                "c-unit-01",
                ConsentScope.parseRequired("accounts balances"),
                NOW,
                Duration.ofMinutes(15)
        ));
        caapRepository.saveHolding(new CaapCustomerHolding("acc-1", "cust-1", "ACCOUNT", "Savings", "AED", "ACTIVE"));
    }

    @Test
    void executesAllTenCaapOperationsAndEnforcesIdempotencyAcrossCommands() {
        CaapRegistration reg = service.initialiseRegistration("idem-r1", "cust-1", "lfi-1", "UAE_PASS");
        assertEquals(reg.registrationId(),
                service.initialiseRegistration("idem-r1", "cust-1", "lfi-1", "UAE_PASS").registrationId());

        CaapRegistration active = service.completeRegistration("idem-rc1", reg.registrationId(), "assurance-1");
        assertEquals(CaapOperationStatus.ACTIVE, active.status());
        assertEquals(active, service.completeRegistration("idem-rc1", reg.registrationId(), "assurance-1"));

        assertEquals(1, service.listCustomerHoldings("cust-1", 10).size());

        var aug = service.augmentConsent("idem-a1", "c-unit-01", "cust-1", List.of("acc-1"), null);
        assertEquals(aug, service.augmentConsent("idem-a1", "c-unit-01", "cust-1", List.of("acc-1"), null));

        CaapChallenge ch = service.initialiseChallenge("idem-ch1", "c-unit-01", "cust-1", "UAE_PASS_PUSH");
        assertEquals(ch, service.initialiseChallenge("idem-ch1", "c-unit-01", "cust-1", "UAE_PASS_PUSH"));
        assertEquals(CaapOperationStatus.INITIATED, service.queryChallenge(ch.challengeId()).status());

        CaapChallenge done = service.completeChallenge("idem-chc1", ch.challengeId(), "VERIFIED", "ok-assert");
        assertEquals(done, service.completeChallenge("idem-chc1", ch.challengeId(), "VERIFIED", "ok-assert"));

        CaapConsentValidationResult valid = service.validateConsent("c-unit-01", "cust-1");
        assertTrue(valid.valid());
        assertEquals("Authorised", valid.consentStatus());

        String jwe = piiCipher.encryptPiiPayload("{\"emiratesId\":\"784-1990-0000000-1\"}");
        assertEquals("{\"emiratesId\":\"784-1990-0000000-1\"}",
                service.decryptPii(jwe, "CONSENT_AUGMENTATION").decryptedPayload());

        CaapRegistration dereg = service.deregister("idem-d1", reg.registrationId(), "USER_REQUEST");
        assertEquals(CaapOperationStatus.DEREGISTERED, dereg.status());
        assertEquals(dereg, service.deregister("idem-d1", reg.registrationId(), "USER_REQUEST"));

        // After deregistration, consent validation and holdings listing fail closed
        assertErr("CAAP_REGISTRATION_INACTIVE", () -> service.validateConsent("c-unit-01", "cust-1"));
        assertErr("CAAP_REGISTRATION_INACTIVE", () -> service.listCustomerHoldings("cust-1", 5));
        // Completing an already deregistered registration fails closed
        assertErr("CAAP_INVALID_STATE", () -> service.completeRegistration("idem-rc-bad", reg.registrationId(), "ref"));
    }

    @Test
    void enforcesValidationNotFoundLimitKillSwitchAndTamperedJweFailClosed() {
        // Feature kill switch
        OzoneConnectCaapService disabled = new OzoneConnectCaapService(
                consentRepository, caapRepository, piiCipher, 3, 120L, false);
        CaapException offEx = assertThrows(CaapException.class, () ->
                disabled.initialiseRegistration("idem-off", "cust-1", "lfi-1", "UAE_PASS"));
        assertEquals("CAAP_FEATURE_DISABLED", offEx.errorCode());
        assertEquals(CaapException.ErrorCategory.FEATURE_DISABLED, offEx.category());

        // Validation errors
        assertErr("INVALID_CAAP_REQUEST", () -> service.initialiseRegistration("", "cust-1", "lfi-1", "UAE_PASS"));
        assertErr("INVALID_CAAP_REQUEST", () -> service.initialiseRegistration("k1", "cust-1", "lfi-1", "SMS_OTP"));
        assertErr("INVALID_CAAP_REQUEST", () -> service.decryptPii("not.a.valid.jwe", "IDENTITY_VERIFICATION"));
        assertErr("INVALID_CAAP_REQUEST", () -> service.decryptPii("a.b.c.d.e", "UNKNOWN_PURPOSE"));

        // Not found errors
        assertErr("CAAP_NOT_FOUND", () -> service.completeRegistration("k2", "reg-missing", "ref"));
        assertErr("CAAP_NOT_FOUND", () -> service.deregister("k3", "reg-missing", "reason"));
        assertErr("CAAP_NOT_FOUND", () -> service.queryChallenge("ch-missing"));
        assertErr("CAAP_NOT_FOUND", () -> service.completeChallenge("k4", "ch-missing", "VERIFIED", "ok"));
        assertErr("CAAP_NOT_FOUND", () -> service.augmentConsent("k5", "c-missing", "cust-1", List.of("acc-1"), List.of()));
        assertErr("CAAP_NOT_FOUND", () -> service.validateConsent("c-missing", "cust-1"));

        // Augment without active registration or empty holdings
        assertErr("CAAP_REGISTRATION_INACTIVE", () ->
                service.augmentConsent("k6", "c-unit-01", "cust-1", List.of("acc-1"), List.of()));
        CaapRegistration r1 = service.initialiseRegistration("kr1", "cust-1", "lfi-1", "BIOMETRIC");
        service.completeRegistration("krc1", r1.registrationId(), "bio-1");
        assertErr("INVALID_CAAP_REQUEST", () ->
                service.augmentConsent("k7", "c-unit-01", "cust-1", List.of(), List.of()));
        assertErr("CAAP_CONSENT_NOT_AUGMENTED", () ->
                service.initialiseChallenge("k8", "c-unit-01", "cust-1", "UAE_PASS_PUSH"));

        // Challenge channel and missing assertion validation
        service.augmentConsent("k9", "c-unit-01", "cust-1", List.of("acc-1"), List.of());
        assertErr("INVALID_CAAP_REQUEST", () ->
                service.initialiseChallenge("k10", "c-unit-01", "cust-1", "EMAIL"));
        CaapChallenge ch = service.initialiseChallenge("k11", "c-unit-01", "cust-1", "BIOMETRIC_FIDO2");
        assertErr("INVALID_CAAP_REQUEST", () ->
                service.completeChallenge("k12", ch.challengeId(), "UNKNOWN_OUTCOME", "x"));
        assertErr("INVALID_CAAP_REQUEST", () ->
                service.completeChallenge("k13", ch.challengeId(), "VERIFIED", " "));

        // Max items cap (configured to 3; r1 is 1)
        service.initialiseRegistration("kr2", "cust-2", "lfi-1", "UAE_PASS");
        service.initialiseRegistration("kr3", "cust-3", "lfi-1", "UAE_PASS");
        CaapException limitEx = assertThrows(CaapException.class, () ->
                service.initialiseRegistration("kr4", "cust-4", "lfi-1", "UAE_PASS"));
        assertEquals("CAAP_LIMIT_EXCEEDED", limitEx.errorCode());
        assertEquals(CaapException.ErrorCategory.LIMIT_EXCEEDED, limitEx.category());
    }

    @Test
    void queryChallengeTransitionsExpiredChallengeDeterministically() {
        CaapRegistration r1 = service.initialiseRegistration("kr-exp", "cust-1", "lfi-1", "UAE_PASS");
        service.completeRegistration("krc-exp", r1.registrationId(), "uaepass-1");
        service.augmentConsent("ka-exp", "c-unit-01", "cust-1", List.of("acc-1"), List.of());
        CaapChallenge ch = service.initialiseChallenge("kch-exp", "c-unit-01", "cust-1", "UAE_PASS_PUSH");

        OzoneConnectCaapService laterService = new OzoneConnectCaapService(
                consentRepository,
                caapRepository,
                piiCipher,
                3,
                120L,
                true,
                Clock.fixed(NOW.plusSeconds(121), ZoneOffset.UTC)
        );
        CaapChallenge expired = laterService.queryChallenge(ch.challengeId());
        assertEquals(CaapOperationStatus.EXPIRED, expired.status());
    }

    private static void assertErr(String expectedCode, Runnable action) {
        CaapException ex = assertThrows(CaapException.class, action::run);
        assertEquals(expectedCode, ex.errorCode());
    }
}
