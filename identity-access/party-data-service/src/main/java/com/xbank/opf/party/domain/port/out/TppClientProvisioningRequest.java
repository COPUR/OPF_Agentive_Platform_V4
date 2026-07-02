package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.TppRiskRating;

public record TppClientProvisioningRequest(
        String applicationId,
        String tppName,
        String requestedScopes,
        TppRiskRating riskRating
) {
}
