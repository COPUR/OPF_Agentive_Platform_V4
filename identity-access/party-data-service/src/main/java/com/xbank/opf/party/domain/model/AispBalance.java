package com.xbank.opf.party.domain.model;

import java.time.Instant;

public record AispBalance(
        String accountId,
        String balanceType,
        String amount,
        String currency,
        String creditDebitIndicator,
        Instant dateTime
) {
}
