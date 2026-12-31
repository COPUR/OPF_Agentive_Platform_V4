package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.MonitorAmlFraudRiskUseCase;
import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import com.xbank.opf.party.domain.model.AmlFraudDecisionState;
import com.xbank.opf.party.domain.model.AmlFraudMonitoringException;
import com.xbank.opf.party.domain.model.AmlFraudPolicyThresholds;
import com.xbank.opf.party.domain.model.AmlFraudResponseAction;
import com.xbank.opf.party.domain.model.PaymentRiskEvaluationCommand;
import com.xbank.opf.party.domain.model.TppRiskIndicators;
import com.xbank.opf.party.domain.port.out.AmlFraudMonitoringPort;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure Java 25 single-domain application service evaluating TPP-supplied AML and fraud risk indicators
 * on the payment hot path with step-up / compliance holds, SHA-256 hash-chained auditing, and O(1) I/O budget.
 */
public final class AmlFraudMonitoringService implements MonitorAmlFraudRiskUseCase {

    private final AmlFraudMonitoringPort monitoringPort;
    private final AmlFraudPolicyThresholds thresholds;
    private final int maxAssessments;
    private final int maxAuditEntries;
    private final boolean enabled;
    private final Clock clock;

    public AmlFraudMonitoringService(
            AmlFraudMonitoringPort monitoringPort,
            AmlFraudPolicyThresholds thresholds,
            int maxAssessments,
            int maxAuditEntries,
            boolean enabled
    ) {
        this(monitoringPort, thresholds, maxAssessments, maxAuditEntries, enabled, Clock.systemUTC());
    }

    public AmlFraudMonitoringService(
            AmlFraudMonitoringPort monitoringPort,
            AmlFraudPolicyThresholds thresholds,
            int maxAssessments,
            int maxAuditEntries,
            boolean enabled,
            Clock clock
    ) {
        this.monitoringPort = Objects.requireNonNull(monitoringPort, "monitoringPort");
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
        if (maxAssessments < 1) {
            throw new IllegalArgumentException("maxAssessments must be >= 1");
        }
        if (maxAuditEntries < 1) {
            throw new IllegalArgumentException("maxAuditEntries must be >= 1");
        }
        this.maxAssessments = maxAssessments;
        this.maxAuditEntries = maxAuditEntries;
        this.enabled = enabled;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public AmlFraudAssessmentDecision evaluatePaymentRisk(PaymentRiskEvaluationCommand command) {
        ensureEnabled();
        if (command == null) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RISK_INDICATORS",
                    "Payment risk evaluation command is required"
            );
        }

        Instant now = clock.instant();
        TppRiskIndicators indicators = command.riskIndicators();
        List<String> triggered = new ArrayList<>();
        int score = indicators.tppRiskScore();
        boolean criticalFlag = false;

        if (indicators.sanctionsWatchlistHit()) {
            triggered.add("SANCTIONS_WATCHLIST_HIT");
            score = Math.max(score, 95);
            criticalFlag = true;
        }
        if (indicators.accountTakeoverSuspected()) {
            triggered.add("ACCOUNT_TAKEOVER_SUSPECTED");
            score = Math.max(score, 90);
            criticalFlag = true;
        }
        if (indicators.highRiskJurisdiction()) {
            triggered.add("HIGH_RISK_JURISDICTION");
            score = Math.max(score, 85);
            criticalFlag = true;
        }

        int stepUpCap = thresholds.manualReviewThreshold() - 1;
        if (indicators.velocityAnomaly()) {
            triggered.add("VELOCITY_ANOMALY");
            if (!criticalFlag && score < thresholds.manualReviewThreshold()) {
                score = Math.min(stepUpCap, score + 10);
            }
        }
        if (indicators.newBeneficiary() && command.amount().compareTo(thresholds.highValueAmountAed()) >= 0) {
            triggered.add("NEW_BENEFICIARY_HIGH_AMOUNT");
            if (!criticalFlag && score < thresholds.manualReviewThreshold()) {
                score = Math.min(stepUpCap, score + 10);
            }
        }
        if (indicators.customerSessionAgeSeconds() < 15 && indicators.newBeneficiary()) {
            triggered.add("SHORT_SESSION_NEW_BENEFICIARY");
            if (!criticalFlag && score < thresholds.manualReviewThreshold()) {
                score = Math.min(stepUpCap, score + 5);
            }
        }

        AmlFraudDecisionState state;
        boolean stepUpRequired = false;
        boolean manualReviewRequired = false;
        if (criticalFlag || score >= thresholds.manualReviewThreshold()) {
            state = AmlFraudDecisionState.HELD_COMPLIANCE_REVIEW;
            manualReviewRequired = true;
        } else if (score >= thresholds.stepUpThreshold() || indicators.velocityAnomaly()) {
            state = AmlFraudDecisionState.HELD_STEP_UP_AUTH;
            stepUpRequired = true;
        } else {
            state = AmlFraudDecisionState.EVALUATED_ALLOW;
        }

        String assessmentId = "asmt-" + UUID.randomUUID().toString().substring(0, 12);
        String auditId = "aud-aml-" + UUID.randomUUID().toString().substring(0, 12);
        AmlFraudAssessmentDecision candidate = new AmlFraudAssessmentDecision(
                assessmentId,
                command.paymentId(),
                command.consentId(),
                command.idempotencyKey(),
                command.tppId(),
                command.payloadFingerprint(),
                state,
                score,
                state.isSettlementPermitted(),
                stepUpRequired,
                manualReviewRequired,
                false,
                triggered,
                indicators,
                1,
                auditId,
                0L,
                "",
                null,
                null,
                now,
                now
        );

        AmlFraudMonitoringPort.AuditSpec auditSpec = new AmlFraudMonitoringPort.AuditSpec(
                auditId,
                command.tppId(),
                "EVALUATE_RISK",
                "NONE",
                state.name(),
                triggered.isEmpty() ? "LOW_RISK_CLEARED" : String.join(",", triggered),
                now
        );

        AmlFraudMonitoringPort.PersistResult persisted = monitoringPort.recordEvaluationAtomically(
                candidate, auditSpec, maxAssessments, maxAuditEntries
        );
        return switch (persisted.status()) {
            case CREATED -> persisted.decision();
            case IDEMPOTENT_REPLAY_MATCH -> persisted.decision();
            case IDEMPOTENCY_PAYLOAD_CONFLICT -> throw AmlFraudMonitoringException.conflict(
                    "IDEMPOTENCY_PAYLOAD_CONFLICT",
                    "Idempotency-Key was already used for a different AML/fraud payment payload"
            );
        };
    }

    @Override
    public AmlFraudAssessmentDecision respondToHeldAssessment(
            String assessmentId,
            String idempotencyKey,
            AmlFraudResponseAction action,
            String operatorActor,
            String reason
    ) {
        ensureEnabled();
        if (assessmentId == null || assessmentId.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "assessmentId is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "idempotencyKey is required");
        }
        if (action == null) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "action is required");
        }
        if (operatorActor == null || operatorActor.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "operatorActor is required");
        }
        if (reason == null || reason.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "reason is required");
        }

        String trimmedId = assessmentId.trim();
        String trimmedKey = idempotencyKey.trim();
        Optional<AmlFraudAssessmentDecision> replayed =
                monitoringPort.findResponseByIdempotencyKey(trimmedId, trimmedKey);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        AmlFraudAssessmentDecision current = monitoringPort.findByAssessmentId(trimmedId)
                .orElseThrow(() -> AmlFraudMonitoringException.notFound(
                        "ASSESSMENT_NOT_FOUND",
                        "AML/fraud assessment not found: " + trimmedId
                ));

        AmlFraudDecisionState nextState = resolveResponseTransition(current.state(), action);
        Instant now = clock.instant();
        String auditId = "aud-aml-" + UUID.randomUUID().toString().substring(0, 12);
        AmlFraudAssessmentDecision updated = current.withResponseTransition(
                nextState,
                operatorActor.trim(),
                reason.trim(),
                auditId,
                0L,
                "",
                now
        );
        AmlFraudMonitoringPort.AuditSpec auditSpec = new AmlFraudMonitoringPort.AuditSpec(
                auditId,
                operatorActor.trim(),
                action.name(),
                current.state().name(),
                nextState.name(),
                reason.trim(),
                now
        );
        return monitoringPort.updateAssessmentAndAudit(trimmedKey, updated, auditSpec, maxAuditEntries);
    }

    @Override
    public List<AmlFraudAuditEvent> getAuditTrail(String assessmentId) {
        ensureEnabled();
        if (assessmentId == null || assessmentId.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_AUDIT_QUERY", "assessmentId is required");
        }
        return monitoringPort.findAuditTrailByAssessmentId(assessmentId.trim());
    }

    @Override
    public boolean verifyAuditChainIntegrity() {
        ensureEnabled();
        return monitoringPort.verifyAuditChainIntegrity();
    }

    private static AmlFraudDecisionState resolveResponseTransition(
            AmlFraudDecisionState current,
            AmlFraudResponseAction action
    ) {
        return switch (action) {
            case COMPLETE_STEP_UP -> {
                if (current != AmlFraudDecisionState.HELD_STEP_UP_AUTH) {
                    throw AmlFraudMonitoringException.conflict(
                            "ILLEGAL_RISK_DECISION_TRANSITION",
                            "COMPLETE_STEP_UP is only legal from HELD_STEP_UP_AUTH, current state: " + current
                    );
                }
                yield AmlFraudDecisionState.CLEARED_AFTER_RESPONSE;
            }
            case APPROVE_REVIEW -> {
                if (current != AmlFraudDecisionState.HELD_COMPLIANCE_REVIEW) {
                    throw AmlFraudMonitoringException.conflict(
                            "ILLEGAL_RISK_DECISION_TRANSITION",
                            "APPROVE_REVIEW is only legal from HELD_COMPLIANCE_REVIEW, current state: " + current
                    );
                }
                yield AmlFraudDecisionState.CLEARED_AFTER_RESPONSE;
            }
            case BLOCK_PAYMENT -> {
                if (current != AmlFraudDecisionState.HELD_STEP_UP_AUTH
                        && current != AmlFraudDecisionState.HELD_COMPLIANCE_REVIEW) {
                    throw AmlFraudMonitoringException.conflict(
                            "ILLEGAL_RISK_DECISION_TRANSITION",
                            "BLOCK_PAYMENT is only legal from a held state, current state: " + current
                    );
                }
                yield AmlFraudDecisionState.BLOCKED_REJECTED;
            }
        };
    }

    private void ensureEnabled() {
        if (!enabled) {
            throw AmlFraudMonitoringException.disabled("Real-time AML and fraud risk monitoring is disabled by configuration");
        }
    }
}
