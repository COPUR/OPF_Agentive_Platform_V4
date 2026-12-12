package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.model.ProviderEntitlement;

import java.util.List;

public record ProviderEntitlementResult(
        AclSliceStatus status,
        String subjectId,
        String tier,
        List<String> scopes,
        String errorCode,
        String message,
        AclEvidenceEvent evidence
) {
    public ProviderEntitlementResult {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }

    public static ProviderEntitlementResult permitted(ProviderEntitlement entitlement, AclEvidenceEvent evidence) {
        return new ProviderEntitlementResult(
                AclSliceStatus.PERMITTED,
                entitlement.subjectId(),
                entitlement.tier(),
                entitlement.scopes(),
                null,
                "Provider entitlement lookup succeeded",
                evidence
        );
    }

    public static ProviderEntitlementResult failure(AclSliceStatus status, String subjectId, String errorCode, String message, AclEvidenceEvent evidence) {
        return new ProviderEntitlementResult(status, subjectId, null, List.of(), errorCode, message, evidence);
    }
}
