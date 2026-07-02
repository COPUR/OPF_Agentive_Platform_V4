package com.xbank.opf.patterns.harness;

import org.springframework.stereotype.Service;

@Service
public class AiDataSanitizer {

    public String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }

        String sanitized = value;
        sanitized = sanitized.replaceAll("\\b784-\\d{4}-\\d{7}-\\d\\b", "[EID_TOKEN]");
        sanitized = sanitized.replaceAll("\\bAE\\d{21}\\b", "[IBAN_TOKEN]");
        sanitized = sanitized.replaceAll("(?i)(\"(?:sourceAccount|targetAccount|destinationAccount|accountId|accountNumber|iban)\"\\s*:\\s*\")[^\"]+(\")", "$1[ACCOUNT_TOKEN]$2");
        sanitized = sanitized.replaceAll("(?i)\\b(account|acct)\\s+([A-Z0-9-]{6,34})\\b", "$1 [ACCOUNT_TOKEN]");
        sanitized = sanitized.replaceAll("(?i)(\"(?:amount|balance|salary|monthlySalary)\"\\s*:\\s*)-?\\d+(?:\\.\\d+)?", "$1\"[AMOUNT_TOKEN]\"");
        sanitized = sanitized.replaceAll("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b", "[EMAIL_TOKEN]");
        sanitized = sanitized.replaceAll("(?<!\\d)(?:\\+971|00971|0)?5\\d{8}(?!\\d)", "[PHONE_TOKEN]");
        return sanitized;
    }
}
