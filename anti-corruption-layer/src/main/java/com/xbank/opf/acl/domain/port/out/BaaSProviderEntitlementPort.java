package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand;
import com.xbank.opf.acl.domain.model.ProviderEntitlement;

public interface BaaSProviderEntitlementPort {
    ProviderEntitlement fetchEntitlement(ProviderEntitlementCommand command);
}
