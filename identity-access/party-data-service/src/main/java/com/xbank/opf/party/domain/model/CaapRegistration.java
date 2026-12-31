package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * BIAN Party Authentication Control Record for a customer's CAAP enrolment on an LFI Ozone Connect endpoint.
 */
public record CaapRegistration(
        String registrationId,
        String customerId,
        String lfiOrganisationId,
        String assuranceMethod,
        String assuranceReference,
        CaapOperationStatus status,
        String deregisterReason,
        Instant createdAt,
        Instant updatedAt
) {
    public CaapRegistration complete(String assuranceRef, Instant now) {
        if (status != CaapOperationStatus.INITIATED) {
            throw new CaapException(
                    "CAAP_INVALID_STATE",
                    CaapException.ErrorCategory.CONFLICT,
                    "Cannot complete CAAP registration from state " + status
            );
        }
        return new CaapRegistration(
                registrationId,
                customerId,
                lfiOrganisationId,
                assuranceMethod,
                assuranceRef,
                CaapOperationStatus.ACTIVE,
                null,
                createdAt,
                now
        );
    }

    public CaapRegistration deregister(String reason, Instant now) {
        if (status == CaapOperationStatus.DEREGISTERED) {
            return this;
        }
        return new CaapRegistration(
                registrationId,
                customerId,
                lfiOrganisationId,
                assuranceMethod,
                assuranceReference,
                CaapOperationStatus.DEREGISTERED,
                reason,
                createdAt,
                now
        );
    }
}
