package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for atomic single-operation hot-path AML/fraud risk persistence and hash-chained auditing.
 */
public interface AmlFraudMonitoringPort {

    enum PersistStatus {
        CREATED,
        IDEMPOTENT_REPLAY_MATCH,
        IDEMPOTENCY_PAYLOAD_CONFLICT
    }

    record AuditSpec(
            String auditId,
            String actor,
            String action,
            String fromState,
            String toState,
            String reason,
            Instant recordedAt
    ) {
    }

    record PersistResult(
            PersistStatus status,
            AmlFraudAssessmentDecision decision,
            AmlFraudAuditEvent auditEvent
    ) {
    }

    PersistResult recordEvaluationAtomically(
            AmlFraudAssessmentDecision candidate,
            AuditSpec auditSpec,
            int maxAssessments,
            int maxAuditEntries
    );

    Optional<AmlFraudAssessmentDecision> findByAssessmentId(String assessmentId);

    Optional<AmlFraudAssessmentDecision> findResponseByIdempotencyKey(String assessmentId, String idempotencyKey);

    AmlFraudAssessmentDecision updateAssessmentAndAudit(
            String responseIdempotencyKey,
            AmlFraudAssessmentDecision updated,
            AuditSpec auditSpec,
            int maxAuditEntries
    );

    List<AmlFraudAuditEvent> findAuditTrailByAssessmentId(String assessmentId);

    boolean verifyAuditChainIntegrity();

    long assessmentCount();

    long totalHotPathStorageOps();
}
