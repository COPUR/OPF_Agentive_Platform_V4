package com.xbank.opf.party.domain.model;

public record AispAccount(
        String accountId,
        String currency,
        String accountType,
        String accountSubType,
        String nickname,
        String iban
) {
}
