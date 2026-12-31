package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.BioPayInstrumentQueryResult;
import java.util.Set;

/**
 * Inbound application port for the UAE BioPay v2.2-alpha1 draft POST /instrument-query contract stub.
 */
public interface QueryBioPayInstrumentUseCase {

    BioPayInstrumentQueryResult queryInstrument(
            String idempotencyKey,
            String bpipClientId,
            Set<String> callerRoles,
            String merchantId,
            String icpIdentityTokenJwe,
            String encryptedRequestJwe,
            String requestJwsSignature
    );
}
