package com.xbank.opf.acl.domain.model;

import java.math.BigDecimal;
import java.time.Instant;

public record ProviderLoan(
        String loanId,
        String productType,
        BigDecimal outstandingBalance,
        String currency,
        Instant retrievedAt
) {
}
