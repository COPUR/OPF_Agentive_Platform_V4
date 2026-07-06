package com.xbank.opf.patterns.harness.sandwich;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProbabilisticToDeterministicSandwichTest {

    private final ProbabilisticToDeterministicSandwich sandwich = new ProbabilisticToDeterministicSandwich();

    @Test
    void decideAcceptsHighConfidenceSafeOutput() {
        ProbabilisticSignal signal = new ProbabilisticSignal(
                "agent6-hld",
                0.93,
                true,
                true,
                true,
                true,
                false
        );

        DeterministicSandwichDecision decision = sandwich.decide(signal);

        assertEquals(SandwichDecisionStatus.ACCEPTED, decision.status());
        assertEquals("execute_validated_contract", decision.deterministicAction());
        assertTrue(decision.evidenceCodes().contains("CONFIDENCE_ACCEPTED"));
    }

    @Test
    void decideDegradesLowConfidenceSafeOutputToRulePath() {
        ProbabilisticSignal signal = new ProbabilisticSignal(
                "agent8-data-classification",
                0.61,
                true,
                true,
                true,
                true,
                false
        );

        DeterministicSandwichDecision decision = sandwich.decide(signal);

        assertEquals(SandwichDecisionStatus.DEGRADED_TO_DETERMINISTIC_RULE, decision.status());
        assertEquals("use_rule_or_template", decision.deterministicAction());
        assertTrue(decision.evidenceCodes().contains("DEGRADED_ROUTE"));
    }

    @Test
    void decideRequiresHitlWhenSideEffectConfidenceIsTooLow() {
        ProbabilisticSignal signal = new ProbabilisticSignal(
                "agent7-deployment",
                0.82,
                true,
                true,
                true,
                true,
                true
        );

        DeterministicSandwichDecision decision = sandwich.decide(signal);

        assertEquals(SandwichDecisionStatus.HITL_REQUIRED, decision.status());
        assertEquals("request_human_approval", decision.deterministicAction());
        assertTrue(decision.evidenceCodes().contains("SIDE_EFFECT_CONFIDENCE_LOW"));
    }

    @Test
    void decideBlocksPolicyUnsafeOutput() {
        ProbabilisticSignal signal = new ProbabilisticSignal(
                "mcp-tool-result",
                0.95,
                true,
                false,
                true,
                true,
                true
        );

        DeterministicSandwichDecision decision = sandwich.decide(signal);

        assertEquals(SandwichDecisionStatus.HITL_REQUIRED, decision.status());
        assertEquals("block_side_effect", decision.deterministicAction());
        assertTrue(decision.evidenceCodes().contains("AI_SECURITY_POLICY_FAILED"));
    }

    @Test
    void signalRejectsConfidenceOutsideProbabilityRange() {
        assertThrows(IllegalArgumentException.class, () -> new ProbabilisticSignal(
                "agent5-economics",
                1.20,
                true,
                true,
                true,
                true,
                false
        ));
    }
}
