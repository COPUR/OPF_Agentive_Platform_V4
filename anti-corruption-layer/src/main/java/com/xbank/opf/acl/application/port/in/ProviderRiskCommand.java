package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclTraceContext;

import java.math.BigDecimal;

public record ProviderRiskCommand(
        String subjectOrAccountId,
        BigDecimal requestedAmount,
        String currency,
        String consentId,
        String tppId,
        String interactionId,
        String traceId,
        long epoch
) {
    public ProviderRiskCommand {
        subjectOrAccountId = AclCommandValidation.requireText(subjectOrAccountId, "subjectOrAccountId");
        if (requestedAmount == null || requestedAmount.signum() <= 0) {
            throw new IllegalArgumentException("requestedAmount must be positive");
        }
        currency = AclCommandValidation.requireText(currency, "currency");
        consentId = AclCommandValidation.requireText(consentId, "consentId");
        tppId = AclCommandValidation.requireText(tppId, "tppId");
        interactionId = AclCommandValidation.requireText(interactionId, "interactionId");
        traceId = AclCommandValidation.requireText(traceId, "traceId");
        AclCommandValidation.requireNonNegativeEpoch(epoch);
    }

    public AclTraceContext traceContext() {
        return new AclTraceContext(traceId, interactionId, epoch);
    }
}
