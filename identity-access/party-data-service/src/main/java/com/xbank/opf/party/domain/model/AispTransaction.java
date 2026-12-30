package com.xbank.opf.party.domain.model;

import java.time.Instant;

public record AispTransaction(
        String transactionId,
        String accountId,
        String amount,
        String currency,
        String creditDebitIndicator,
        String status,
        Instant bookingDateTime,
        String reference
) {
}
