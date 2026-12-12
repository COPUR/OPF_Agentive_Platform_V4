package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand;
import com.xbank.opf.acl.domain.model.BaaSProviderBusinessException;
import com.xbank.opf.acl.domain.model.BaaSProviderTechnicalException;
import com.xbank.opf.acl.domain.model.ProviderEntitlement;
import com.xbank.opf.acl.domain.port.out.BaaSProviderEntitlementPort;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class BaaSProviderEntitlementAdapter implements BaaSProviderEntitlementPort {

    @Override
    public ProviderEntitlement fetchEntitlement(ProviderEntitlementCommand command) {
        if (command.subjectId().startsWith("REVOKED")) {
            throw new BaaSProviderBusinessException("BAAS_ENTITLEMENT_REVOKED", "Subject Open Finance entitlement revoked");
        }
        if (command.subjectId().startsWith("TIMEOUT")) {
            throw new BaaSProviderTechnicalException("BAAS_ENTITLEMENT_TIMEOUT", "BaaS entitlement API timed out");
        }
        return new ProviderEntitlement(command.subjectId(), "FAPI2_RETAIL_PLUS", List.of("READ_ACCOUNTS", "READ_LOANS", "INITIATE_PAYMENTS"));
    }
}
