package com.xbank.opf.mediator.domain.model;

import java.util.Set;

/**
 * Pure-domain policy separating TPP, LFI, CUSTOMER, INTERNAL_OPERATOR, and AGENT_FTE
 * authority across Mediator workflow intents.
 */
public final class MediatorIdentityPolicy {

    private static final Set<MediatorIdentityFamily> INTERNAL_ORCHESTRATION = Set.of(
            MediatorIdentityFamily.LFI,
            MediatorIdentityFamily.INTERNAL_OPERATOR,
            MediatorIdentityFamily.AGENT_FTE
    );
    private static final Set<MediatorIdentityFamily> CUSTOMER_SCA_EVENTS = Set.of(
            MediatorIdentityFamily.CUSTOMER,
            MediatorIdentityFamily.INTERNAL_OPERATOR,
            MediatorIdentityFamily.LFI
    );
    private static final Set<MediatorIdentityFamily> TPP_ADMISSION_EVENTS = Set.of(
            MediatorIdentityFamily.TPP,
            MediatorIdentityFamily.INTERNAL_OPERATOR,
            MediatorIdentityFamily.AGENT_FTE
    );
    private static final Set<MediatorIdentityFamily> HITL_OVERRIDES = Set.of(
            MediatorIdentityFamily.INTERNAL_OPERATOR
    );

    private MediatorIdentityPolicy() {
    }

    public static void assertAuthorized(String intentType, MediatorIdentityFamily identityFamily) {
        if (intentType == null || intentType.isBlank()) {
            throw new IllegalArgumentException("intentType is required");
        }
        String normalizedIntent = intentType.trim().toUpperCase();
        Set<MediatorIdentityFamily> allowed = allowedIdentitiesFor(normalizedIntent);
        if (identityFamily == null || !allowed.contains(identityFamily)) {
            throw new UnauthorizedMediatorIdentityException(identityFamily, normalizedIntent);
        }
    }

    public static Set<MediatorIdentityFamily> allowedIdentitiesFor(String normalizedIntent) {
        return switch (normalizedIntent) {
            case "CUSTOMER_SCA_EVENT", "CONSENT_AUTHORIZATION" -> CUSTOMER_SCA_EVENTS;
            case "TPP_ADMISSION_EVENT" -> TPP_ADMISSION_EVENTS;
            case "HITL_OVERRIDE" -> HITL_OVERRIDES;
            default -> INTERNAL_ORCHESTRATION;
        };
    }
}
