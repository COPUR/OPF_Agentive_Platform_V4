package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.ProviderPayment;

public record ProviderPaymentResult(
        ProviderPaymentStatus status,
        ProviderPayment payment,
        String errorCode,
        String message,
        AclEvidenceEvent evidence
) {
    public static ProviderPaymentResult submitted(ProviderPayment payment, AclEvidenceEvent evidence) {
        return new ProviderPaymentResult(
                ProviderPaymentStatus.SUBMITTED,
                payment,
                null,
                "BaaS provider payment submission accepted",
                evidence
        );
    }

    public static ProviderPaymentResult businessRejected(
            String errorCode,
            String message,
            AclEvidenceEvent evidence
    ) {
        return new ProviderPaymentResult(
                ProviderPaymentStatus.BUSINESS_REJECTED,
                null,
                errorCode,
                message,
                evidence
        );
    }

    public static ProviderPaymentResult technicalUnavailable(
            String errorCode,
            String message,
            AclEvidenceEvent evidence
    ) {
        return new ProviderPaymentResult(
                ProviderPaymentStatus.TECHNICAL_UNAVAILABLE,
                null,
                errorCode,
                message,
                evidence
        );
    }
}
