package com.xbank.opf.party.domain.model;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Segmented LFI account record bound to an API Hub segment tenant (Retail, SME, or Corporate).
 */
public record SegmentedBankAccount(
        String accountId,
        String iban,
        String lfiCode,
        String tenantId,
        LfiCustomerSegment segment,
        String psuId,
        String accountHolderName,
        String currency
) {

    private static final Pattern IBAN_PATTERN = Pattern.compile("^[A-Z]{2}[0-9A-Z]{13,32}$");

    public SegmentedBankAccount {
        accountId = requireText("accountId", accountId);
        iban = validateIban(iban);
        lfiCode = requireText("lfiCode", lfiCode).toUpperCase(Locale.ROOT);
        tenantId = requireText("tenantId", tenantId);
        if (segment == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "segment is required");
        }
        psuId = requireText("psuId", psuId);
        accountHolderName = requireText("accountHolderName", accountHolderName);
        String normCurrency = requireText("currency", currency).toUpperCase(Locale.ROOT);
        if (normCurrency.length() != 3) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "currency must be 3 letters");
        }
        currency = normCurrency;
    }

    public static String validateIban(String rawIban) {
        String trimmed = requireText("iban", rawIban).toUpperCase(Locale.ROOT);
        if (!IBAN_PATTERN.matcher(trimmed).matches()) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "Invalid IBAN format: " + trimmed);
        }
        return trimmed;
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", field + " must not be blank");
        }
        return value.trim();
    }
}
