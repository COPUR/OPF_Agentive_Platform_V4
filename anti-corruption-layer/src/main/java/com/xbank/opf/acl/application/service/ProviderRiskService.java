package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.EvaluateProviderRiskUseCase;
import com.xbank.opf.acl.application.port.in.ProviderRiskCommand;
import com.xbank.opf.acl.application.port.in.ProviderRiskResult;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderRiskPort;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class ProviderRiskService implements EvaluateProviderRiskUseCase {

    private final BaaSProviderRiskPort providerRiskPort;
    private final AclAuditPort auditPort;

    public ProviderRiskService(BaaSProviderRiskPort providerRiskPort, AclAuditPort auditPort) {
        this.providerRiskPort = Objects.requireNonNull(providerRiskPort, "providerRiskPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
    }

    @Override
    public ProviderRiskResult evaluateRisk(ProviderRiskCommand command) {
        Objects.requireNonNull(command, "ProviderRiskCommand is required");
        return AclSliceSupport.execute(
                auditPort,
                command.subjectOrAccountId(),
                command.consentId(),
                command.tppId(),
                command.traceContext(),
                "RISK_PERMITTED",
                "Provider risk evaluation approved",
                () -> providerRiskPort.evaluateRisk(command),
                ProviderRiskResult::permitted,
                (ex, ev) -> ProviderRiskResult.businessRejected(command.subjectOrAccountId(), ex.errorCode(), ex.getMessage(), ev),
                (ex, ev) -> ProviderRiskResult.unavailable(command.subjectOrAccountId(), ex.errorCode(), ex.getMessage(), ev)
        );
    }
}
