package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.ProviderAccount;

public record ProviderAccountQueryResult(
        ProviderAccountQueryStatus status,
        ProviderAccount account,
        String errorCode,
        String message,
        AclEvidenceEvent evidence
) {
    public static ProviderAccountQueryResult permitted(ProviderAccount account, AclEvidenceEvent evidence) {
        return new ProviderAccountQueryResult(
                ProviderAccountQueryStatus.PERMITTED,
                account,
                null,
                "BaaS provider account resource mapped to Open Finance account view",
                evidence
        );
    }

    public static ProviderAccountQueryResult businessRejected(
            String errorCode,
            String message,
            AclEvidenceEvent evidence
    ) {
        return new ProviderAccountQueryResult(
                ProviderAccountQueryStatus.BUSINESS_REJECTED,
                null,
                errorCode,
                message,
                evidence
        );
    }

    public static ProviderAccountQueryResult technicalFallback(ProviderAccount account, AclEvidenceEvent evidence) {
        return new ProviderAccountQueryResult(
                ProviderAccountQueryStatus.TECHNICAL_FALLBACK,
                account,
                null,
                "Fresh silver-copy account resource returned after BaaS provider technical failure",
                evidence
        );
    }

    public static ProviderAccountQueryResult technicalUnavailable(
            String errorCode,
            String message,
            AclEvidenceEvent evidence
    ) {
        return new ProviderAccountQueryResult(
                ProviderAccountQueryStatus.TECHNICAL_UNAVAILABLE,
                null,
                errorCode,
                message,
                evidence
        );
    }
}
