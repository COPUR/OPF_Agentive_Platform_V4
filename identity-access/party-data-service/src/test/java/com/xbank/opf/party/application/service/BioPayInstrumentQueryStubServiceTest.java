package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.BioPayException;
import com.xbank.opf.party.domain.model.BioPayInstrumentQueryResult;
import com.xbank.opf.party.domain.model.BioPayPaymentRail;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBioPayInstrumentQueryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmJwsBioPayCryptoAdapter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BioPayInstrumentQueryStubServiceTest {

    private InMemoryBioPayInstrumentQueryAdapter repository;
    private AesGcmJwsBioPayCryptoAdapter crypto;
    private BioPayInstrumentQueryStubService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryBioPayInstrumentQueryAdapter();
        crypto = new AesGcmJwsBioPayCryptoAdapter();
        service = new BioPayInstrumentQueryStubService(
                repository, crypto, 2, true, Clock.fixed(Instant.parse("2026-12-31T05:30:00Z"), ZoneOffset.UTC));
    }

    @Test
    void returnsSignedEncryptedInstrumentStubAndEnforcesIdempotencyAndLimits() {
        String icpJwe = crypto.encryptPayload("{\"iss\":\"icp.gov.ae\",\"subHash\":\"sha256:abc\"}");
        String reqJwe = crypto.encryptPayload("{\"merchantId\":\"m-1\",\"amount\":\"120.00\",\"currency\":\"AED\"}");
        String sig = crypto.signDetachedPayload(icpJwe + "." + reqJwe);

        BioPayInstrumentQueryResult res = service.queryInstrument(
                "idem-1", "bpip-1", Set.of("biometric-payments"), "m-1", icpJwe, reqJwe, sig);
        assertTrue(res.draftStub());
        assertFalse(res.biometricDataStored());
        assertFalse(res.biometricDataLogged());
        assertEquals(Set.of(BioPayPaymentRail.INSTANT_PAYMENTS, BioPayPaymentRail.CBDC, BioPayPaymentRail.NATIONAL_CARD_SCHEME),
                res.supportedRails());
        assertTrue(crypto.verifyDetachedSignature(res.encryptedInstrumentPayloadJwe(), res.responseJwsSignature()));

        // Identical idempotent replay
        assertEquals(res, service.queryInstrument(
                "idem-1", "bpip-1", Set.of("biometric-payments"), "m-1", icpJwe, reqJwe, sig));

        // Conflicting replay -> 409
        String req2 = crypto.encryptPayload("{\"merchantId\":\"m-1\",\"amount\":\"500.00\",\"currency\":\"AED\"}");
        String sig2 = crypto.signDetachedPayload(icpJwe + "." + req2);
        assertErr("BIOPAY_IDEMPOTENCY_CONFLICT", () ->
                service.queryInstrument("idem-1", "bpip-1", Set.of("biometric-payments"), "m-1", icpJwe, req2, sig2));

        // Second unique query hits limit=2; third exceeds limit -> 422
        service.queryInstrument("idem-2", "bpip-1", Set.of("biometric-payments"), "m-1", icpJwe, req2, sig2);
        BioPayException lim = assertThrows(BioPayException.class, () ->
                service.queryInstrument("idem-3", "bpip-1", Set.of("biometric-payments"), "m-1", icpJwe, req2, sig2));
        assertEquals("BIOPAY_LIMIT_EXCEEDED", lim.errorCode());
        assertEquals(BioPayException.ErrorCategory.LIMIT_EXCEEDED, lim.category());
    }

    @Test
    void enforcesRoleGuardCryptoValidationBiometricDataBanAndKillSwitchFailClosed() {
        String icpJwe = crypto.encryptPayload("{\"iss\":\"icp.gov.ae\",\"subHash\":\"sha256:xyz\"}");
        String reqJwe = crypto.encryptPayload("{\"merchantId\":\"m-2\",\"amount\":\"45.00\"}");
        String sig = crypto.signDetachedPayload(icpJwe + "." + reqJwe);

        // Kill switch disabled
        BioPayInstrumentQueryStubService disabled = new BioPayInstrumentQueryStubService(repository, crypto, 2, false);
        BioPayException offEx = assertThrows(BioPayException.class, () ->
                disabled.queryInstrument("idem-off", "bpip-1", Set.of("biometric-payments"), "m-2", icpJwe, reqJwe, sig));
        assertEquals("BIOPAY_FEATURE_DISABLED", offEx.errorCode());
        assertEquals(BioPayException.ErrorCategory.FEATURE_DISABLED, offEx.category());

        // Missing biometric-payments role -> 403
        BioPayException roleEx = assertThrows(BioPayException.class, () ->
                service.queryInstrument("idem-r", "bpip-1", Set.of("accounts"), "m-2", icpJwe, reqJwe, sig));
        assertEquals("BIOPAY_ROLE_FORBIDDEN", roleEx.errorCode());
        assertEquals(BioPayException.ErrorCategory.ROLE_FORBIDDEN, roleEx.category());
        assertErr("BIOPAY_ROLE_FORBIDDEN", () ->
                service.queryInstrument("idem-r2", "bpip-1", null, "m-2", icpJwe, reqJwe, sig));

        // Blank fields
        assertErr("INVALID_BIOPAY_REQUEST", () ->
                service.queryInstrument("", "bpip-1", Set.of("biometric-payments"), "m-2", icpJwe, reqJwe, sig));

        // Invalid detached JWS signature
        assertErr("BIOPAY_INVALID_SIGNATURE", () ->
                service.queryInstrument("idem-sig", "bpip-1", Set.of("biometric-payments"), "m-2", icpJwe, reqJwe, "bad-sig"));

        // Invalid JWE payload
        String badJweSig = crypto.signDetachedPayload("not-a-jwe." + reqJwe);
        assertErr("BIOPAY_INVALID_ENCRYPTION", () ->
                service.queryInstrument("idem-jwe", "bpip-1", Set.of("biometric-payments"), "m-2", "not-a-jwe", reqJwe, badJweSig));

        // Raw biometric data forbidden in ICP token OR request payload
        String bioIcp = crypto.encryptPayload("{\"faceEmbedding\":[0.1,0.2]}");
        String bioIcpSig = crypto.signDetachedPayload(bioIcp + "." + reqJwe);
        assertErr("BIOPAY_BIOMETRIC_DATA_FORBIDDEN", () ->
                service.queryInstrument("idem-bio1", "bpip-1", Set.of("biometric-payments"), "m-2", bioIcp, reqJwe, bioIcpSig));

        String bioReq = crypto.encryptPayload("{\"fingerprint\":\"raw-minutiae\"}");
        String bioReqSig = crypto.signDetachedPayload(icpJwe + "." + bioReq);
        assertErr("BIOPAY_BIOMETRIC_DATA_FORBIDDEN", () ->
                service.queryInstrument("idem-bio2", "bpip-1", Set.of("biometric-payments"), "m-2", icpJwe, bioReq, bioReqSig));

        assertEquals(0, repository.countQueries());
    }

    private static void assertErr(String expectedCode, Runnable action) {
        BioPayException ex = assertThrows(BioPayException.class, action::run);
        assertEquals(expectedCode, ex.errorCode());
    }
}
