package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderRiskCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderRiskAssessment;
import com.xbank.opf.acl.domain.port.out.BaaSProviderRiskPort;
import org.springframework.stereotype.Component;

@Component
public class BaaSProviderRiskAdapter implements BaaSProviderRiskPort {

    @Override
    public ProviderRiskAssessment evaluateRisk(ProviderRiskCommand command) {
        if (command.subjectOrAccountId().startsWith("TIMEOUT")) {
            throw new BaaSProviderTechnicalException("BAAS_RISK_TIMEOUT", "BaaS risk engine timed out");
        }
        if (command.subjectOrAccountId().startsWith("BLOCK")) {
            throw new BaaSProviderBusinessException("RISK_POLICY_REJECTED", "AML/Fraud blocklist triggered");
        }
        return new ProviderRiskAssessment(command.subjectOrAccountId(), 18, "LOW", "Within FAPI2 behavioral risk bounds");
    }
}
