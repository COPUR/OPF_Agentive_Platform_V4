package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Set;

/**
 * Signed and encrypted draft stub response for UAE BioPay POST /instrument-query (zero biometric persistence/logging).
 */
public record BioPayInstrumentQueryResult(
        String queryId,
        String bpipClientId,
        String merchantId,
        String encryptedInstrumentPayloadJwe,
        String responseJwsSignature,
        Set<BioPayPaymentRail> supportedRails,
        boolean biometricDataStored,
        boolean biometricDataLogged,
        boolean draftStub,
        Instant queriedAt
) {}
