package com.xbank.opf.party.domain.model;

/**
 * Receipt returned when registering an LFI customer-segment API Hub tenant.
 */
public record TenantRegistrationReceipt(
        LfiSegmentTenant tenant,
        boolean duplicate,
        int hotPathQueryCount
) {
}
