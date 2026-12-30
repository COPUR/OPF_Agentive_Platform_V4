package com.xbank.opf.acl.application.service;

import com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand;
import com.xbank.opf.acl.application.port.in.ProviderEntitlementResult;
import com.xbank.opf.acl.application.port.in.QueryProviderEntitlementUseCase;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import com.xbank.opf.acl.domain.port.out.BaaSProviderEntitlementPort;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class ProviderEntitlementService implements QueryProviderEntitlementUseCase {

    private final BaaSProviderEntitlementPort providerEntitlementPort;
    private final AclAuditPort auditPort;

    public ProviderEntitlementService(BaaSProviderEntitlementPort providerEntitlementPort, AclAuditPort auditPort) {
        this.providerEntitlementPort = Objects.requireNonNull(providerEntitlementPort, "providerEntitlementPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
    }

    @Override
    public ProviderEntitlementResult queryEntitlement(ProviderEntitlementCommand command) {
        Objects.requireNonNull(command, "ProviderEntitlementCommand is required");
        return AclSliceSupport.execute(
                auditPort,
                command.subjectId(),
                command.consentId(),
                command.tppId(),
                command.traceContext(),
                "ENTITLEMENT_PERMITTED",
                "Provider entitlement lookup succeeded",
                () -> providerEntitlementPort.fetchEntitlement(command),
                ProviderEntitlementResult::permitted,
                (ex, ev) -> ProviderEntitlementResult.failure(AclSliceStatus.BUSINESS_REJECTED, command.subjectId(), ex.errorCode(), ex.getMessage(), ev),
                (ex, ev) -> ProviderEntitlementResult.failure(AclSliceStatus.TECHNICAL_UNAVAILABLE, command.subjectId(), ex.errorCode(), ex.getMessage(), ev)
        );
    }
}
