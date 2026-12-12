package com.xbank.opf.acl.application.port.in;

public interface EvaluateProviderRiskUseCase {
    ProviderRiskResult evaluateRisk(ProviderRiskCommand command);
}
