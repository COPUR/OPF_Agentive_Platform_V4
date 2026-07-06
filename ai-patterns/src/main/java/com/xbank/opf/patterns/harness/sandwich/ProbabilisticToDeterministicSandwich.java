package com.xbank.opf.patterns.harness.sandwich;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ProbabilisticToDeterministicSandwich {

    private static final double DEFAULT_MINIMUM_CONFIDENCE = 0.75;
    private static final double DEFAULT_SIDE_EFFECT_CONFIDENCE = 0.90;

    private final double minimumConfidence;
    private final double sideEffectConfidence;

    public ProbabilisticToDeterministicSandwich() {
        this(DEFAULT_MINIMUM_CONFIDENCE, DEFAULT_SIDE_EFFECT_CONFIDENCE);
    }

    public ProbabilisticToDeterministicSandwich(double minimumConfidence, double sideEffectConfidence) {
        validateThreshold("minimumConfidence", minimumConfidence);
        validateThreshold("sideEffectConfidence", sideEffectConfidence);
        if (sideEffectConfidence < minimumConfidence) {
            throw new IllegalArgumentException("sideEffectConfidence must be greater than or equal to minimumConfidence");
        }
        this.minimumConfidence = minimumConfidence;
        this.sideEffectConfidence = sideEffectConfidence;
    }

    public DeterministicSandwichDecision decide(ProbabilisticSignal signal) {
        if (!signal.schemaValid()) {
            return hitl(signal, "Output schema failed deterministic validation", "block_side_effect", "SCHEMA_INVALID");
        }
        if (!signal.policySafe() || !signal.piiSafe()) {
            return hitl(signal, "AI security or PII policy failed", "block_side_effect", "AI_SECURITY_POLICY_FAILED");
        }
        if (signal.sideEffectRequested() && !signal.memoryTrusted()) {
            return hitl(signal, "Side effect requested with untrusted memory context", "block_side_effect", "MEMORY_TRUST_FAILED");
        }
        if (signal.sideEffectRequested() && signal.confidence() < sideEffectConfidence) {
            return hitl(signal, "Side effect confidence below deterministic approval threshold", "request_human_approval", "SIDE_EFFECT_CONFIDENCE_LOW");
        }
        if (signal.confidence() < minimumConfidence) {
            return new DeterministicSandwichDecision(
                    SandwichDecisionStatus.DEGRADED_TO_DETERMINISTIC_RULE,
                    "Model confidence below execution threshold",
                    "use_rule_or_template",
                    signal.confidence(),
                    List.of("CONFIDENCE_LOW", "DEGRADED_ROUTE")
            );
        }
        return new DeterministicSandwichDecision(
                SandwichDecisionStatus.ACCEPTED,
                "Probabilistic output passed deterministic sandwich gates",
                "execute_validated_contract",
                signal.confidence(),
                List.of("SCHEMA_VALID", "POLICY_SAFE", "CONFIDENCE_ACCEPTED")
        );
    }

    private DeterministicSandwichDecision hitl(ProbabilisticSignal signal, String reason, String action, String evidenceCode) {
        return new DeterministicSandwichDecision(
                SandwichDecisionStatus.HITL_REQUIRED,
                reason,
                action,
                signal.confidence(),
                List.of(evidenceCode, "HITL_REQUIRED")
        );
    }

    private static void validateThreshold(String name, double value) {
        if (value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(name + " must be between 0.0 and 1.0");
        }
    }
}
