package com.xbank.opf.party.domain.model;

/**
 * Customer account or insurance policy holding exposed to Nebras CAAP for consent account/policy selection.
 */
public record CaapCustomerHolding(
        String holdingId,
        String customerId,
        String holdingType,
        String productName,
        String currency,
        String status
) {}
