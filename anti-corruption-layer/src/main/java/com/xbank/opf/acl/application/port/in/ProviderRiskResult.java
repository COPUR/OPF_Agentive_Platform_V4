package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.model.ProviderRiskAssessment;

public record ProviderRiskResult(
        AclSliceStatus status,
        String subjectOrAccountId,
        int riskScore,
        String riskBand,
        String errorCode,
        String message,
        AclEvidenceEvent evidence
) {
    public static ProviderRiskResult permitted(ProviderRiskAssessment assessment, AclEvidenceEvent evidence) {
        return new ProviderRiskResult(
                AclSliceStatus.PERMITTED,
                assessment.subjectOrAccountId(),
                assessment.riskScore(),
                assessment.riskBand(),
                null,
                assessment.rationale(),
                evidence
        );
    }

    public static ProviderRiskResult businessRejected(String subjectOrAccountId, String errorCode, String message, AclEvidenceEvent evidence) {
        return new ProviderRiskResult(AclSliceStatus.BUSINESS_REJECTED, subjectOrAccountId, 95, "HIGH", errorCode, message, evidence);
    }

    public static ProviderRiskResult unavailable(String subjectOrAccountId, String errorCode, String message, AclEvidenceEvent evidence) {
        return new ProviderRiskResult(AclSliceStatus.TECHNICAL_UNAVAILABLE, subjectOrAccountId, -1, "UNKNOWN", errorCode, message, evidence);
    }
}
