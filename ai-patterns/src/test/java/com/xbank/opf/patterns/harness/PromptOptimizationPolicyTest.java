package com.xbank.opf.patterns.harness;

import com.xbank.opf.patterns.harness.PromptOptimizationPolicy.FallbackTemplate;
import com.xbank.opf.patterns.harness.PromptOptimizationPolicy.OptimizationDecision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptOptimizationPolicyTest {

    private final PromptOptimizationPolicy policy = new PromptOptimizationPolicy();

    @Test
    void compactsWhitespaceDeduplicatesLinesAndPreservesPiiTokens() {
        String bloatedPrompt = """
                Review   account   [PII_ACCOUNT_1]   with   IBAN   [PII_IBAN_1]


                Review account [PII_ACCOUNT_1] with IBAN [PII_IBAN_1]
                Check    CBUAE    consent    expiry
                """;

        OptimizationDecision decision = policy.optimize(bloatedPrompt, FallbackTemplate.ACCOUNT_SUMMARY);

        assertFalse(decision.fallbackUsed());
        assertEquals(
                "Review account [PII_ACCOUNT_1] with IBAN [PII_IBAN_1]\nCheck CBUAE consent expiry",
                decision.optimizedPrompt()
        );
        assertTrue(decision.optimizedCharCount() < decision.originalCharCount());
        assertTrue(decision.estimatedTokensSaved() > 0);
    }

    @Test
    void appliesDeterministicFallbackForNullBlankOrControlOnlyPrompts() {
        OptimizationDecision nullDecision = policy.optimize(null, FallbackTemplate.PAYMENT_VALIDATION);
        OptimizationDecision blankDecision = policy.optimize("   \n\t  ", FallbackTemplate.COMPLIANCE_REVIEW);
        OptimizationDecision controlDecision = policy.optimize("\u0000\u0007\u0008", null);

        assertTrue(nullDecision.fallbackUsed());
        assertEquals(FallbackTemplate.PAYMENT_VALIDATION.template(), nullDecision.optimizedPrompt());

        assertTrue(blankDecision.fallbackUsed());
        assertEquals(FallbackTemplate.COMPLIANCE_REVIEW.template(), blankDecision.optimizedPrompt());

        assertTrue(controlDecision.fallbackUsed());
        assertEquals(FallbackTemplate.GENERAL_ASSISTANCE.template(), controlDecision.optimizedPrompt());
    }

    @Test
    void truncatesOverlongPromptDeterministicallyWithinBudget() {
        String hugePrompt = "Summarize CBUAE Open Finance control requirement. ".repeat(30);

        OptimizationDecision decision = policy.optimize(hugePrompt, 120, FallbackTemplate.COMPLIANCE_REVIEW);

        assertFalse(decision.fallbackUsed());
        assertTrue(decision.optimizedPrompt().length() <= 120);
        assertTrue(decision.optimizedPrompt().endsWith("[TRUNCATED]"));
        assertTrue(decision.estimatedTokensSaved() > 100);
    }

    @Test
    void isStatelessAndValidatesMaxCharsThreshold() {
        String input = "Validate   FAPI 2.0   DPoP   proof";
        OptimizationDecision first = policy.optimize(input, FallbackTemplate.COMPLIANCE_REVIEW);
        OptimizationDecision second = policy.optimize(input, FallbackTemplate.COMPLIANCE_REVIEW);

        assertEquals(first, second);
        assertThrows(IllegalArgumentException.class,
                () -> policy.optimize(input, 10, FallbackTemplate.GENERAL_ASSISTANCE));
    }
}
