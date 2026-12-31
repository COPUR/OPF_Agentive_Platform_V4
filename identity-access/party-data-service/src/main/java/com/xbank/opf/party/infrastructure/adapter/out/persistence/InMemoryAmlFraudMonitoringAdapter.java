package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import com.xbank.opf.party.domain.model.AmlFraudMonitoringException;
import com.xbank.opf.party.domain.port.out.AmlFraudMonitoringPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Thread-safe single-operation hot-path persistence and SHA-256 hash-chained audit adapter
 * for OPF-73 UAE Open Finance v2.1 AML/fraud monitoring.
 */
@Component
public class InMemoryAmlFraudMonitoringAdapter implements AmlFraudMonitoringPort {

    private final Object monitor = new Object();
    private final Map<String, AmlFraudAssessmentDecision> byAssessmentId = new LinkedHashMap<>();
    private final Map<String, String> assessmentIdByScopedIdemKey = new LinkedHashMap<>();
    private final Map<String, AmlFraudAssessmentDecision> responsesByKey = new LinkedHashMap<>();
    private final List<AmlFraudAuditEvent> auditChain = new ArrayList<>();
    private final AtomicLong hotPathOps = new AtomicLong(0L);

    @Override
    public PersistResult recordEvaluationAtomically(
            AmlFraudAssessmentDecision candidate,
            AuditSpec auditSpec,
            int maxAssessments,
            int maxAuditEntries
    ) {
        synchronized (monitor) {
            hotPathOps.incrementAndGet();
            String scopedKey = candidate.tppId() + "::" + candidate.idempotencyKey();
            String existingId = assessmentIdByScopedIdemKey.get(scopedKey);
            if (existingId != null) {
                AmlFraudAssessmentDecision existing = byAssessmentId.get(existingId);
                if (!Objects.equals(existing.payloadFingerprint(), candidate.payloadFingerprint())) {
                    return new PersistResult(PersistStatus.IDEMPOTENCY_PAYLOAD_CONFLICT, existing, null);
                }
                AmlFraudAuditEvent replayEvent = appendAuditLocked(
                        existing,
                        new AuditSpec(
                                auditSpec.auditId(),
                                auditSpec.actor(),
                                "IDEMPOTENT_REPLAY",
                                existing.state().name(),
                                existing.state().name(),
                                "IDEMPOTENT_REPLAY_RETURNED",
                                auditSpec.recordedAt()
                        ),
                        maxAuditEntries
                );
                AmlFraudAssessmentDecision replayed = existing.asIdempotentReplay(
                        replayEvent.auditId(), replayEvent.sequence(), replayEvent.entryHash()
                );
                return new PersistResult(PersistStatus.IDEMPOTENT_REPLAY_MATCH, replayed, replayEvent);
            }

            if (byAssessmentId.size() >= maxAssessments) {
                throw AmlFraudMonitoringException.limitExceeded(
                        "AML_ASSESSMENT_CAPACITY_EXCEEDED",
                        "AML/fraud assessment store capacity reached: " + maxAssessments
                );
            }

            AmlFraudAuditEvent createdAudit = appendAuditLocked(candidate, auditSpec, maxAuditEntries);
            AmlFraudAssessmentDecision saved = candidate.withAudit(
                    createdAudit.auditId(), createdAudit.sequence(), createdAudit.entryHash()
            );
            byAssessmentId.put(saved.assessmentId(), saved);
            assessmentIdByScopedIdemKey.put(scopedKey, saved.assessmentId());
            return new PersistResult(PersistStatus.CREATED, saved, createdAudit);
        }
    }

    @Override
    public Optional<AmlFraudAssessmentDecision> findByAssessmentId(String assessmentId) {
        synchronized (monitor) {
            return Optional.ofNullable(byAssessmentId.get(assessmentId));
        }
    }

    @Override
    public Optional<AmlFraudAssessmentDecision> findResponseByIdempotencyKey(String assessmentId, String idempotencyKey) {
        synchronized (monitor) {
            return Optional.ofNullable(responsesByKey.get(assessmentId + "::" + idempotencyKey));
        }
    }

    @Override
    public AmlFraudAssessmentDecision updateAssessmentAndAudit(
            String responseIdempotencyKey,
            AmlFraudAssessmentDecision updated,
            AuditSpec auditSpec,
            int maxAuditEntries
    ) {
        synchronized (monitor) {
            AmlFraudAuditEvent auditEvent = appendAuditLocked(updated, auditSpec, maxAuditEntries);
            AmlFraudAssessmentDecision persisted = updated.withAudit(
                    auditEvent.auditId(), auditEvent.sequence(), auditEvent.entryHash()
            );
            byAssessmentId.put(persisted.assessmentId(), persisted);
            responsesByKey.put(persisted.assessmentId() + "::" + responseIdempotencyKey, persisted);
            return persisted;
        }
    }

    @Override
    public List<AmlFraudAuditEvent> findAuditTrailByAssessmentId(String assessmentId) {
        synchronized (monitor) {
            List<AmlFraudAuditEvent> matches = new ArrayList<>();
            for (AmlFraudAuditEvent event : auditChain) {
                if (assessmentId.equals(event.assessmentId())) {
                    matches.add(event);
                }
            }
            return List.copyOf(matches);
        }
    }

    @Override
    public boolean verifyAuditChainIntegrity() {
        synchronized (monitor) {
            String expectedPrev = AmlFraudAuditEvent.GENESIS_HASH;
            for (int i = 0; i < auditChain.size(); i++) {
                AmlFraudAuditEvent entry = auditChain.get(i);
                if (entry.sequence() != (i + 1L) || !entry.verifyIntegrity(expectedPrev)) {
                    return false;
                }
                expectedPrev = entry.entryHash();
            }
            return true;
        }
    }

    @Override
    public long assessmentCount() {
        synchronized (monitor) {
            return byAssessmentId.size();
        }
    }

    @Override
    public long totalHotPathStorageOps() {
        return hotPathOps.get();
    }

    private AmlFraudAuditEvent appendAuditLocked(
            AmlFraudAssessmentDecision decision,
            AuditSpec spec,
            int maxAuditEntries
    ) {
        if (auditChain.size() >= maxAuditEntries) {
            throw AmlFraudMonitoringException.limitExceeded(
                    "AML_AUDIT_CAPACITY_EXCEEDED",
                    "AML/fraud audit chain capacity reached: " + maxAuditEntries
            );
        }
        long nextSeq = auditChain.size() + 1L;
        String prevHash = auditChain.isEmpty()
                ? AmlFraudAuditEvent.GENESIS_HASH
                : auditChain.get(auditChain.size() - 1).entryHash();
        AmlFraudAuditEvent entry = AmlFraudAuditEvent.create(
                nextSeq,
                spec.auditId(),
                decision.assessmentId(),
                decision.paymentId(),
                decision.idempotencyKey(),
                decision.tppId(),
                spec.actor(),
                spec.action(),
                spec.fromState(),
                spec.toState(),
                decision.computedRiskScore(),
                decision.triggeredIndicators(),
                AmlFraudAuditEvent.hashPrefix(decision.recordedIndicators().deviceFingerprint()),
                AmlFraudAuditEvent.hashPrefix(decision.recordedIndicators().psuIpAddress()),
                spec.reason(),
                prevHash,
                spec.recordedAt()
        );
        auditChain.add(entry);
        return entry;
    }
}
