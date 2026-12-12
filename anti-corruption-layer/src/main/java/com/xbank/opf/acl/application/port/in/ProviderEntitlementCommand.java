package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclTraceContext;

public record ProviderEntitlementCommand(
        String subjectId,
        String consentId,
        String tppId,
        String interactionId,
        String traceId,
        long epoch
) {
    public ProviderEntitlementCommand {
        subjectId = AclCommandValidation.requireText(subjectId, "subjectId");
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
