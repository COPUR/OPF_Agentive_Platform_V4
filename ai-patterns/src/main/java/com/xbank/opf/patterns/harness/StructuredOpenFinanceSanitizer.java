package com.xbank.opf.patterns.harness;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.xbank.opf.patterns.harness.PiiTokenVault.PiiCategory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Structured JSON sanitizer for Open Finance payloads. Classifies JSON fields by schema
 * semantics (EID, IBAN, account references, email, phone, monetary amounts) and inspects
 * embedded free text so raw PII is replaced with deterministic vault tokens before entering
 * any prompt or memory context.
 */
@Service
public class StructuredOpenFinanceSanitizer {

    private static final Pattern EID_PATTERN = Pattern.compile("\\b784-\\d{4}-\\d{7}-\\d\\b");
    private static final Pattern IBAN_PATTERN = Pattern.compile("\\bAE\\d{21}\\b");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(?:\\+971|00971|0)?5\\d{8}(?!\\d)");
    private static final Pattern ACCOUNT_TEXT_PATTERN = Pattern.compile("(?i)\\b(account|acct)\\s+([A-Z0-9-]{6,34})\\b");

    private static final Map<String, PiiCategory> FIELD_CLASSIFICATIONS = Map.ofEntries(
            Map.entry("eid", PiiCategory.EID),
            Map.entry("emiratesid", PiiCategory.EID),
            Map.entry("nationalid", PiiCategory.EID),
            Map.entry("iban", PiiCategory.IBAN),
            Map.entry("creditoriban", PiiCategory.IBAN),
            Map.entry("debtoriban", PiiCategory.IBAN),
            Map.entry("destinationiban", PiiCategory.IBAN),
            Map.entry("accountid", PiiCategory.ACCOUNT),
            Map.entry("sourceaccount", PiiCategory.ACCOUNT),
            Map.entry("targetaccount", PiiCategory.ACCOUNT),
            Map.entry("destinationaccount", PiiCategory.ACCOUNT),
            Map.entry("accountnumber", PiiCategory.ACCOUNT),
            Map.entry("creditoraccount", PiiCategory.ACCOUNT),
            Map.entry("debtoraccount", PiiCategory.ACCOUNT),
            Map.entry("email", PiiCategory.EMAIL),
            Map.entry("emailaddress", PiiCategory.EMAIL),
            Map.entry("contactemail", PiiCategory.EMAIL),
            Map.entry("phone", PiiCategory.PHONE),
            Map.entry("phonenumber", PiiCategory.PHONE),
            Map.entry("mobile", PiiCategory.PHONE),
            Map.entry("mobilenumber", PiiCategory.PHONE),
            Map.entry("msisdn", PiiCategory.PHONE),
            Map.entry("amount", PiiCategory.AMOUNT),
            Map.entry("balance", PiiCategory.AMOUNT),
            Map.entry("salary", PiiCategory.AMOUNT),
            Map.entry("monthlysalary", PiiCategory.AMOUNT),
            Map.entry("instructedamount", PiiCategory.AMOUNT),
            Map.entry("availablebalance", PiiCategory.AMOUNT)
    );

    private final ObjectMapper objectMapper;

    public StructuredOpenFinanceSanitizer() {
        this(new ObjectMapper());
    }

    public StructuredOpenFinanceSanitizer(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper is required");
    }

    public SanitizationResult sanitize(String payload, PiiTokenVault vault) {
        Objects.requireNonNull(vault, "PiiTokenVault is required");
        if (payload == null || payload.isBlank()) {
            return new SanitizationResult(payload, 0, Set.of());
        }

        EnumSet<PiiCategory> detected = EnumSet.noneOf(PiiCategory.class);
        int[] tokenizedCount = new int[]{0};

        String trimmed = payload.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                JsonNode root = objectMapper.readTree(trimmed);
                JsonNode sanitizedNode = sanitizeNode(null, root, vault, detected, tokenizedCount);
                String serialized = objectMapper.writeValueAsString(sanitizedNode);
                return new SanitizationResult(serialized, tokenizedCount[0], Collections.unmodifiableSet(detected));
            } catch (JsonProcessingException ignored) {
                // Fall through to free-text tokenization if payload is malformed JSON
            }
        }

        String sanitizedText = sanitizeFreeText(payload, vault, detected, tokenizedCount);
        return new SanitizationResult(sanitizedText, tokenizedCount[0], Collections.unmodifiableSet(detected));
    }

    public String sanitize(String payload) {
        return sanitize(payload, new PiiTokenVault()).sanitizedPayload();
    }

    public String reconstructForApprovedDownstream(
            String tokenizedPayload,
            PiiTokenVault vault,
            boolean downstreamApproved
    ) {
        Objects.requireNonNull(vault, "PiiTokenVault is required");
        return vault.reconstruct(tokenizedPayload, downstreamApproved);
    }

    private JsonNode sanitizeNode(
            String fieldName,
            JsonNode node,
            PiiTokenVault vault,
            EnumSet<PiiCategory> detected,
            int[] tokenizedCount
    ) {
        if (node == null || node.isNull()) {
            return node;
        }
        if (node.isObject()) {
            ObjectNode result = objectMapper.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                result.set(entry.getKey(), sanitizeNode(entry.getKey(), entry.getValue(), vault, detected, tokenizedCount));
            }
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = objectMapper.createArrayNode();
            for (JsonNode element : node) {
                result.add(sanitizeNode(fieldName, element, vault, detected, tokenizedCount));
            }
            return result;
        }

        PiiCategory fieldCategory = classifyField(fieldName);
        if (fieldCategory != null) {
            String rawValue = node.asText();
            if (!rawValue.isBlank()) {
                String token = vault.tokenize(fieldCategory, rawValue);
                detected.add(fieldCategory);
                tokenizedCount[0]++;
                return TextNode.valueOf(token);
            }
            return node;
        }

        if (node.isTextual()) {
            String sanitizedText = sanitizeFreeText(node.asText(), vault, detected, tokenizedCount);
            return TextNode.valueOf(sanitizedText);
        }
        return node;
    }

    private String sanitizeFreeText(
            String text,
            PiiTokenVault vault,
            EnumSet<PiiCategory> detected,
            int[] tokenizedCount
    ) {
        String current = text;
        current = replacePattern(current, EID_PATTERN, PiiCategory.EID, vault, detected, tokenizedCount);
        current = replacePattern(current, IBAN_PATTERN, PiiCategory.IBAN, vault, detected, tokenizedCount);
        current = replacePattern(current, EMAIL_PATTERN, PiiCategory.EMAIL, vault, detected, tokenizedCount);
        current = replacePattern(current, PHONE_PATTERN, PiiCategory.PHONE, vault, detected, tokenizedCount);

        Matcher accountMatcher = ACCOUNT_TEXT_PATTERN.matcher(current);
        StringBuilder buffer = new StringBuilder();
        while (accountMatcher.find()) {
            String prefix = accountMatcher.group(1);
            String accountRef = accountMatcher.group(2);
            String token = vault.tokenize(PiiCategory.ACCOUNT, accountRef);
            detected.add(PiiCategory.ACCOUNT);
            tokenizedCount[0]++;
            accountMatcher.appendReplacement(buffer, Matcher.quoteReplacement(prefix + " " + token));
        }
        accountMatcher.appendTail(buffer);
        return buffer.toString();
    }

    private String replacePattern(
            String input,
            Pattern pattern,
            PiiCategory category,
            PiiTokenVault vault,
            EnumSet<PiiCategory> detected,
            int[] tokenizedCount
    ) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder buffer = new StringBuilder();
        while (matcher.find()) {
            String raw = matcher.group(0);
            String token = vault.tokenize(category, raw);
            detected.add(category);
            tokenizedCount[0]++;
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(token));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private static PiiCategory classifyField(String fieldName) {
        if (fieldName == null || fieldName.isBlank()) {
            return null;
        }
        String normalized = fieldName.toLowerCase(Locale.ROOT).replaceAll("[_\\-\\s]", "");
        return FIELD_CLASSIFICATIONS.get(normalized);
    }

    public record SanitizationResult(
            String sanitizedPayload,
            int tokenizedFieldCount,
            Set<PiiCategory> detectedCategories
    ) {
    }
}
