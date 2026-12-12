package com.xbank.opf.acl.application.port.in;

public interface QueryProviderEntitlementUseCase {
    ProviderEntitlementResult queryEntitlement(ProviderEntitlementCommand command);
}
