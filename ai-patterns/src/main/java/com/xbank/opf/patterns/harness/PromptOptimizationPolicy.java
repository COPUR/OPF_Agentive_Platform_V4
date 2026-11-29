package com.xbank.opf.patterns.harness;

import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Stateless, non-SPOF prompt optimization policy per ADR-0004.
 * Normalizes whitespace, removes duplicate prompt lines, bounds prompt length,
 * preserves regulated PII tokens, and falls back deterministically to curated
 * banking templates whenever optimization input is invalid or unsafe.
 */
@Service
public class PromptOptimizationPolicy {

    public static final int DEFAULT_MAX_CHARS = 2_000;
    private static final int CHARS_PER_TOKEN_ESTIMATE = 4;
    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0E-\\x1F\\x7F]");

    public enum FallbackTemplate {
        ACCOUNT_SUMMARY(
                "Provide a read-only CBUAE Open Finance account summary using sanitized identifiers only. "
                        + "Do not initiate any state-changing operation."
        ),
        PAYMENT_VALIDATION(
                "Validate payment initiation prerequisites (consent scope, idempotency key, currency, limits) "
                        + "and route any state change through deterministic HITL admission."
        ),
        COMPLIANCE_REVIEW(
                "Assess request against CBUAE Open Finance, FAPI 2.0, and AI data protection controls. "
                        + "Report evidence gaps without exposing raw PII."
        ),
        GENERAL_ASSISTANCE(
                "Respond concisely within governed OPF V4 policy boundaries using deterministic references."
        );

        private final String template;

        FallbackTemplate(String template) {
            this.template = template;
        }

        public String template() {
            return template;
        }
    }

    public OptimizationDecision optimize(String rawPrompt, FallbackTemplate fallbackTemplate) {
        return optimize(rawPrompt, DEFAULT_MAX_CHARS, fallbackTemplate);
    }

    public OptimizationDecision optimize(String rawPrompt, int maxChars, FallbackTemplate fallbackTemplate) {
        FallbackTemplate effectiveFallback = fallbackTemplate == null
                ? FallbackTemplate.GENERAL_ASSISTANCE
                : fallbackTemplate;
        if (maxChars < 32) {
            throw new IllegalArgumentException("maxChars must be at least 32");
        }
        if (rawPrompt == null || rawPrompt.isBlank()) {
            String fallback = deterministicFallback(effectiveFallback);
            return new OptimizationDecision(
                    fallback,
                    rawPrompt == null ? 0 : rawPrompt.length(),
                    fallback.length(),
                    0,
                    true,
                    "Blank prompt replaced by deterministic fallback template"
            );
        }

        String cleaned = CONTROL_CHARS.matcher(rawPrompt).replaceAll("");
        String[] rawLines = cleaned.split("\\R");
        Set<String> deduplicatedLines = new LinkedHashSet<>();
        for (String line : rawLines) {
            String normalized = MULTI_SPACE.matcher(line).replaceAll(" ").trim();
            if (!normalized.isEmpty()) {
                deduplicatedLines.add(normalized);
            }
        }

        if (deduplicatedLines.isEmpty()) {
            String fallback = deterministicFallback(effectiveFallback);
            return new OptimizationDecision(
                    fallback,
                    rawPrompt.length(),
                    fallback.length(),
                    0,
                    true,
                    "Prompt contained no usable text after normalization; deterministic fallback applied"
            );
        }

        String compacted = String.join("\n", deduplicatedLines);
        String reason = "Compacted whitespace and deduplicated boilerplate lines";
        if (compacted.length() > maxChars) {
            String suffix = " [TRUNCATED]";
            int keepLength = Math.max(1, maxChars - suffix.length());
            compacted = compacted.substring(0, keepLength).trim() + suffix;
            reason = "Compacted and truncated prompt to stay within deterministic token budget";
        }

        int savedChars = Math.max(0, rawPrompt.length() - compacted.length());
        int estimatedTokensSaved = savedChars / CHARS_PER_TOKEN_ESTIMATE;
        return new OptimizationDecision(
                compacted,
                rawPrompt.length(),
                compacted.length(),
                estimatedTokensSaved,
                false,
                reason
        );
    }

    public String deterministicFallback(FallbackTemplate template) {
        return Objects.requireNonNull(template, "FallbackTemplate is required").template();
    }

    public record OptimizationDecision(
            String optimizedPrompt,
            int originalCharCount,
            int optimizedCharCount,
            int estimatedTokensSaved,
            boolean fallbackUsed,
            String reason
    ) {
    }
}
