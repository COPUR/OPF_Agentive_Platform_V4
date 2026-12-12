package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.application.port.in.ProviderRiskCommand;
import com.xbank.opf.acl.domain.model.ProviderRiskAssessment;

public interface BaaSProviderRiskPort {
    ProviderRiskAssessment evaluateRisk(ProviderRiskCommand command);
}
