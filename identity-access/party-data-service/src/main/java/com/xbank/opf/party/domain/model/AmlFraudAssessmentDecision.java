package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Immutable Control Record representing an AML/fraud risk assessment and its current settlement hold state.
 */
public record AmlFraudAssessmentDecision(
        String assessmentId,
        String paymentId,
        String consentId,
        String idempotencyKey,
        String tppId,
        String payloadFingerprint,
        AmlFraudDecisionState state,
        int computedRiskScore,
        boolean settlementPermitted,
        boolean stepUpRequired,
        boolean manualReviewRequired,
        boolean idempotentReplay,
        List<String> triggeredIndicators,
        TppRiskIndicators recordedIndicators,
        int hotPathIoOps,
        String auditId,
        long auditSequence,
        String auditHash,
        String responseActor,
        String responseReason,
        Instant evaluatedAt,
        Instant updatedAt
) {

    public AmlFraudAssessmentDecision {
        triggeredIndicators = triggeredIndicators == null ? List.of() : List.copyOf(triggeredIndicators);
    }

    public AmlFraudAssessmentDecision withAudit(String newAuditId, long newSeq, String newHash) {
        return new AmlFraudAssessmentDecision(
                assessmentId, paymentId, consentId, idempotencyKey, tppId, payloadFingerprint,
                state, computedRiskScore, settlementPermitted, stepUpRequired, manualReviewRequired,
                false, triggeredIndicators, recordedIndicators, hotPathIoOps,
                newAuditId, newSeq, newHash, responseActor, responseReason, evaluatedAt, updatedAt
        );
    }

    public AmlFraudAssessmentDecision asIdempotentReplay(String newAuditId, long newSeq, String newHash) {
        return new AmlFraudAssessmentDecision(
                assessmentId, paymentId, consentId, idempotencyKey, tppId, payloadFingerprint,
                state, computedRiskScore, settlementPermitted, stepUpRequired, manualReviewRequired,
                true, triggeredIndicators, recordedIndicators, hotPathIoOps,
                newAuditId, newSeq, newHash, responseActor, responseReason, evaluatedAt, updatedAt
        );
    }

    public AmlFraudAssessmentDecision withResponseTransition(
            AmlFraudDecisionState nextState,
            String actor,
            String reason,
            String newAuditId,
            long newSeq,
            String newHash,
            Instant transitionTime
    ) {
        return new AmlFraudAssessmentDecision(
                assessmentId, paymentId, consentId, idempotencyKey, tppId, payloadFingerprint,
                nextState, computedRiskScore, nextState.isSettlementPermitted(), false, false,
                false, triggeredIndicators, recordedIndicators, hotPathIoOps,
                newAuditId, newSeq, newHash, actor, reason, evaluatedAt, transitionTime
        );
    }
}
