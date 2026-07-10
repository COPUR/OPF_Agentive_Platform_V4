package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclTraceContext;

public record ProviderAccountQueryCommand(
        String accountId,
        String consentId,
        String tppId,
        String interactionId,
        String traceId,
        long epoch
) {
    public ProviderAccountQueryCommand {
        accountId = requireText(accountId, "accountId");
        consentId = requireText(consentId, "consentId");
        tppId = requireText(tppId, "tppId");
        interactionId = requireText(interactionId, "interactionId");
        traceId = requireText(traceId, "traceId");
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch cannot be negative");
        }
    }

    public AclTraceContext traceContext() {
        return new AclTraceContext(traceId, interactionId, epoch);
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }
}
