package com.xbank.opf.acl.domain.model;

public record ProviderRiskAssessment(
        String subjectOrAccountId,
        int riskScore,
        String riskBand,
        String rationale
) {
}
