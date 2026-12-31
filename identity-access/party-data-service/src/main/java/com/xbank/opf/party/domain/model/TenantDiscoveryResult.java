package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Multi-tenant discovery outcome resolving Confirmation of Payee and AISP endpoints for a segmented LFI account.
 */
public record TenantDiscoveryResult(
        String lfiCode,
        String iban,
        TenantDiscoveryStrategy strategy,
        LfiSegmentTenant selectedTenant,
        List<String> triedTenants,
        LfiCustomerSegment matchedSegment,
        String copEndpointUri,
        String accountsEndpointUri,
        int hotPathQueryCount,
        Instant discoveredAt
) {
    public TenantDiscoveryResult {
        triedTenants = triedTenants == null ? List.of() : List.copyOf(triedTenants);
    }
}
