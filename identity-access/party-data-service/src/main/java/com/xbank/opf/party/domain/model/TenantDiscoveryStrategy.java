package com.xbank.opf.party.domain.model;

/**
 * Discovery resolution strategy when selecting an LFI segment tenant for an IBAN.
 */
public enum TenantDiscoveryStrategy {
    DIRECT_SEGMENT_MATCH,
    MULTI_TENANT_FALLBACK_SCAN
}
