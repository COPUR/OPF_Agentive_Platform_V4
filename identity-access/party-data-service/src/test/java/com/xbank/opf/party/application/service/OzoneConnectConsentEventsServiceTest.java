package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.ConsentActionAugmentResult;
import com.xbank.opf.party.domain.model.ConsentActionValidationResult;
import com.xbank.opf.party.domain.model.ConsentEventException;
import com.xbank.opf.party.domain.model.ConsentLifecycleEventResult;
import com.xbank.opf.party.domain.model.ConsentLifecycleState;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentEventsAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OzoneConnectConsentEventsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T07:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private InMemoryConsentEventsAdapter eventsAdapter;
    private OzoneConnectConsentEventsService service;

    @BeforeEach
    void setUp() {
        consentRepository = new InMemoryConsentRepository();
        eventsAdapter = new InMemoryConsentEventsAdapter();
        service = new OzoneConnectConsentEventsService(
                consentRepository, eventsAdapter, 4, true, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void validatesSupportedConsentsAndRejectsUnsupportedOnesWithClearReasons() {
        ConsentActionValidationResult ok = service.validateConsentAction(
                "c-val-1", "tpp-1", "PAYMENT_INITIATION", List.of("InitiatePayment"), NOW.plusSeconds(600), "AED");
        assertTrue(ok.accepted());
        assertEquals("SUPPORTED_CONSENT", ok.reasonCode());

        ConsentActionValidationResult badType = service.validateConsentAction(
                "c-val-2", "tpp-1", "CRYPTO_MARGIN", List.of("ReadAccountsBasic"), NOW.plusSeconds(600), "AED");
        assertFalse(badType.accepted());
        assertEquals("UNSUPPORTED_CONSENT_TYPE", badType.reasonCode());

        ConsentActionValidationResult badPerm = service.validateConsentAction(
                "c-val-3", "tpp-1", "VRP", List.of("DeleteLedger"), NOW.plusSeconds(600), "AED");
        assertFalse(badPerm.accepted());
        assertEquals("UNSUPPORTED_PERMISSION", badPerm.reasonCode());

        ConsentActionValidationResult expired = service.validateConsentAction(
                "c-val-4", "tpp-1", "INSURANCE", List.of("ReadInsurancePolicies"), NOW.minusSeconds(10), "AED");
        assertFalse(expired.accepted());
        assertEquals("CONSENT_EXPIRED", expired.reasonCode());

        ConsentActionValidationResult badCcy = service.validateConsentAction(
                "c-val-5", "tpp-1", "FX", List.of("InitiateFx"), NOW.plusSeconds(600), "ZZZ");
        assertFalse(badCcy.accepted());
        assertEquals("UNSUPPORTED_CURRENCY", badCcy.reasonCode());
    }

    @Test
    void handlesAllFiveLifecycleStatesSyncsLocalConsentAndSupportsIdempotentAugmentAndPatch() {
        // Augment idempotency & conflict
        ConsentActionAugmentResult aug = service.augmentConsentAction(
                "idem-a1", "c-life-1", "tpp-1", "cust-1", "ACCOUNT_ACCESS",
                List.of("ReadAccountsBasic"), List.of("acc-1"), Map.of("segment", "RETAIL"));
        assertEquals(aug, service.augmentConsentAction(
                "idem-a1", "c-life-1", "tpp-1", "cust-1", "ACCOUNT_ACCESS",
                List.of("ReadAccountsBasic"), List.of("acc-1"), Map.of("segment", "RETAIL")));
        assertErr("CONSENT_EVENT_IDEMPOTENCY_CONFLICT", () -> service.augmentConsentAction(
                "idem-a1", "c-life-1", "tpp-1", "cust-1", "ACCOUNT_ACCESS",
                List.of("ReadAccountsBasic"), List.of("acc-999"), Map.of()));
        assertErr("UNSUPPORTED_CONSENT_TYPE", () -> service.augmentConsentAction(
                "idem-a2", "c-life-1", "tpp-1", "cust-1", "UNKNOWN_TYPE",
                List.of("ReadAccountsBasic"), List.of("acc-1"), null));

        // 1. CREATED -> AUTHORISED -> EXPIRED
        service.postConsentEvent("e1", "c-life-1", "tpp-1", "ACCOUNT_ACCESS",
                "CREATED", List.of("ReadAccountsBasic"), NOW.plusSeconds(600), null, NOW);
        assertEquals(ConsentStatus.AWAITING_AUTHORISATION, consentRepository.findById("c-life-1").orElseThrow().status());

        service.postConsentEvent("e2", "c-life-1", "tpp-1", "ACCOUNT_ACCESS",
                "AUTHORISED", List.of("ReadAccountsBasic"), NOW.plusSeconds(600), null, NOW.plusSeconds(1));
        assertEquals(ConsentStatus.AUTHORISED, consentRepository.findById("c-life-1").orElseThrow().status());

        ConsentLifecycleEventResult exp = service.patchConsentEvent(
                "e3", "c-life-1", "EXPIRED", NOW.plusSeconds(2), "TTL_REACHED", NOW.plusSeconds(2));
        assertEquals(ConsentLifecycleState.EXPIRED, exp.state());
        // Replay of PATCH event is deduplicated
        assertTrue(service.patchConsentEvent(
                "e3", "c-life-1", "EXPIRED", NOW.plusSeconds(2), "TTL_REACHED", NOW.plusSeconds(2)).duplicate());
        assertEquals(ConsentLifecycleState.EXPIRED, service.getConsentRecord("c-life-1").state());

        // 2. CREATED -> REJECTED
        service.postConsentEvent("e4", "c-life-2", "tpp-1", "VRP",
                "CREATED", List.of("ManageVrp"), NOW.plusSeconds(600), null, NOW);
        ConsentLifecycleEventResult rej = service.postConsentEvent("e5", "c-life-2", "tpp-1", "VRP",
                "REJECTED", List.of("ManageVrp"), NOW.plusSeconds(600), "USER_DECLINED", NOW.plusSeconds(1));
        assertEquals(ConsentLifecycleState.REJECTED, rej.state());
        assertEquals(ConsentStatus.REVOKED, consentRepository.findById("c-life-2").orElseThrow().status());
        assertErr("CONSENT_EVENT_INVALID_TRANSITION", () -> service.patchConsentEvent(
                "e6", "c-life-2", "AUTHORISED", null, null, NOW.plusSeconds(2)));
    }

    @Test
    void enforcesValidationNotFoundLimitAndKillSwitchFailClosed() {
        OzoneConnectConsentEventsService disabled = new OzoneConnectConsentEventsService(
                consentRepository, eventsAdapter, 4, false);
        ConsentEventException offEx = assertThrows(ConsentEventException.class, () ->
                disabled.validateConsentAction("c1", "tpp-1", "ACCOUNT_ACCESS", List.of("ReadAccountsBasic"), null, null));
        assertEquals("CONSENT_EVENTS_FEATURE_DISABLED", offEx.errorCode());
        assertEquals(ConsentEventException.ErrorCategory.FEATURE_DISABLED, offEx.category());

        assertErr("INVALID_CONSENT_EVENT_REQUEST", () ->
                service.validateConsentAction("", "tpp-1", "ACCOUNT_ACCESS", List.of("ReadAccountsBasic"), null, null));
        assertErr("INVALID_CONSENT_EVENT_REQUEST", () ->
                service.postConsentEvent("e-bad", "c1", "tpp-1", "ACCOUNT_ACCESS", "BOGUS_EVENT", List.of("ReadAccountsBasic"), null, null, NOW));
        assertErr("CONSENT_EVENT_NOT_FOUND", () -> service.getConsentRecord("c-missing"));
        assertErr("CONSENT_EVENT_NOT_FOUND", () -> service.patchConsentEvent("e-miss", "c-missing", "REVOKED", null, "r", NOW));
        assertErr("CONSENT_EVENT_NOT_FOUND", () -> service.postConsentEvent(
                "e-miss2", "c-missing", "tpp-1", "ACCOUNT_ACCESS", "AUTHORISED", List.of("ReadAccountsBasic"), null, null, NOW));

        // Max items cap (4 consents max; create 4 then 5th fails with 422 LIMIT_EXCEEDED)
        for (int i = 1; i <= 4; i++) {
            service.postConsentEvent("ec-" + i, "c-cap-" + i, "tpp-1", "ACCOUNT_ACCESS",
                    "CREATED", List.of("ReadAccountsBasic"), NOW.plusSeconds(600), null, NOW);
        }
        ConsentEventException limEx = assertThrows(ConsentEventException.class, () ->
                service.postConsentEvent("ec-5", "c-cap-5", "tpp-1", "ACCOUNT_ACCESS",
                        "CREATED", List.of("ReadAccountsBasic"), NOW.plusSeconds(600), null, NOW));
        assertEquals("CONSENT_EVENTS_LIMIT_EXCEEDED", limEx.errorCode());
        assertEquals(ConsentEventException.ErrorCategory.LIMIT_EXCEEDED, limEx.category());
    }

    private static void assertErr(String expectedCode, Runnable action) {
        ConsentEventException ex = assertThrows(ConsentEventException.class, action::run);
        assertEquals(expectedCode, ex.errorCode());
    }
}
