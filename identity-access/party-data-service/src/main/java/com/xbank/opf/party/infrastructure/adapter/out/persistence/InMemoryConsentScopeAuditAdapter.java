package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-safe append-only compliance audit adapter maintaining a bounded, anchored monotonic
 * SHA-256 hash chain with O(1) per-consent indexing, filtered cursor pagination, and zero
 * filesystem I/O (OPF-134 / OPF-152).
 */
public class InMemoryConsentScopeAuditAdapter implements ConsentScopeAuditPort {

    public static final int DEFAULT_MAX_ENTRIES = 10_000;
    public static final int HARD_MAX_ENTRIES = 100_000;

    private final int maxEntries;
    private final Deque<ConsentScopeAuditEntry> chain = new ArrayDeque<>();
    private final Map<String, Deque<ConsentScopeAuditEntry>> byConsentId = new HashMap<>();

    private long nextSequence = 1L;
    private long anchorSequence = 0L;
    private String anchorPreviousHash = ConsentScopeAuditEntry.GENESIS_HASH;
    private String headHash = ConsentScopeAuditEntry.GENESIS_HASH;
    private long headSequence = 0L;

    public InMemoryConsentScopeAuditAdapter() {
        this(DEFAULT_MAX_ENTRIES);
    }

    public InMemoryConsentScopeAuditAdapter(int maxEntries) {
        if (maxEntries < 1 || maxEntries > HARD_MAX_ENTRIES) {
            throw new IllegalArgumentException(
                    "maxEntries must be between 1 and " + HARD_MAX_ENTRIES);
        }
        this.maxEntries = maxEntries;
    }

    @Override
    public synchronized ConsentScopeAuditEntry append(
            String auditId,
            String consentId,
            String clientId,
            String interactionId,
            ConsentScopeEnforcementDecision.Outcome outcome,
            String reasonCode,
            String requestedScope,
            String grantedScope,
            Instant recordedAt
    ) {
        long seq = nextSequence++;
        ConsentScopeAuditEntry entry = ConsentScopeAuditEntry.create(
                seq,
                auditId,
                consentId,
                clientId,
                interactionId,
                outcome,
                reasonCode,
                requestedScope,
                grantedScope,
                headHash,
                recordedAt
        );
        chain.addLast(entry);
        if (consentId != null) {
            byConsentId.computeIfAbsent(consentId, ignored -> new ArrayDeque<>()).addLast(entry);
        }
        headHash = entry.entryHash();
        headSequence = seq;

        while (chain.size() > maxEntries) {
            ConsentScopeAuditEntry evicted = chain.removeFirst();
            anchorSequence = evicted.sequence();
            anchorPreviousHash = evicted.entryHash();
            if (evicted.consentId() != null) {
                Deque<ConsentScopeAuditEntry> bucket = byConsentId.get(evicted.consentId());
                if (bucket != null) {
                    bucket.pollFirst();
                    if (bucket.isEmpty()) {
                        byConsentId.remove(evicted.consentId());
                    }
                }
            }
        }
        return entry;
    }

    @Override
    public synchronized List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
        if (consentId == null) {
            return List.of();
        }
        Deque<ConsentScopeAuditEntry> bucket = byConsentId.get(consentId);
        return bucket == null ? List.of() : List.copyOf(bucket);
    }

    @Override
    public synchronized List<ConsentScopeAuditEntry> findAll() {
        return List.copyOf(chain);
    }

    @Override
    public synchronized int retainedSize() {
        return chain.size();
    }

    @Override
    public synchronized boolean verifyChainIntegrity() {
        return verifyLocked(null, Instant.EPOCH).chainVerified();
    }

    @Override
    public synchronized ConsentScopeAuditPage query(ConsentScopeAuditQuery criteria, Instant now) {
        Objects.requireNonNull(criteria, "criteria is required");
        Objects.requireNonNull(now, "now is required");
        Deque<ConsentScopeAuditEntry> bucket = byConsentId.get(criteria.consentId());
        List<ConsentScopeAuditEntry> pageEntries = new ArrayList<>();
        int totalMatching = 0;
        if (bucket != null) {
            for (ConsentScopeAuditEntry entry : bucket) {
                if (criteria.outcome() != null && entry.outcome() != criteria.outcome()) {
                    continue;
                }
                if (criteria.interactionId() != null
                        && !criteria.interactionId().equals(entry.interactionId())) {
                    continue;
                }
                if (criteria.afterSequence() != null && entry.sequence() <= criteria.afterSequence()) {
                    continue;
                }
                totalMatching++;
                if (pageEntries.size() < criteria.limit()) {
                    pageEntries.add(entry);
                }
            }
        }
        boolean verified = verifyLocked(null, now).chainVerified();
        return new ConsentScopeAuditPage(
                criteria.consentId(),
                verified,
                anchorSequence,
                anchorPreviousHash,
                headSequence,
                headHash,
                totalMatching,
                totalMatching > criteria.limit(),
                pageEntries
        );
    }

    @Override
    public synchronized ConsentScopeAuditVerificationReport verifyIntegrityReport(
            String consentId,
            Instant verifiedAt
    ) {
        Objects.requireNonNull(verifiedAt, "verifiedAt is required");
        return verifyLocked(consentId, verifiedAt);
    }

    private ConsentScopeAuditVerificationReport verifyLocked(String consentId, Instant verifiedAt) {
        String expectedPrevious = anchorPreviousHash;
        long expectedSeq = anchorSequence + 1L;
        boolean verified = true;
        Long firstBroken = null;
        String detail = "";
        long consentCount = 0L;
        long grantedCount = 0L;
        long deniedCount = 0L;

        for (ConsentScopeAuditEntry entry : chain) {
            boolean matchesConsent = consentId == null || consentId.isBlank()
                    || Objects.equals(consentId, entry.consentId());
            if (matchesConsent) {
                consentCount++;
                if (entry.outcome() == ConsentScopeEnforcementDecision.Outcome.GRANTED) {
                    grantedCount++;
                } else {
                    deniedCount++;
                }
            }
            if (verified) {
                if (entry.sequence() != expectedSeq || !entry.verifyIntegrity(expectedPrevious)) {
                    verified = false;
                    firstBroken = entry.sequence();
                    detail = "SHA-256 hash chain integrity violation at sequence " + entry.sequence();
                } else {
                    expectedPrevious = entry.entryHash();
                    expectedSeq++;
                }
            }
        }

        return new ConsentScopeAuditVerificationReport(
                consentId,
                verified,
                chain.size(),
                consentCount,
                grantedCount,
                deniedCount,
                anchorSequence,
                anchorPreviousHash,
                headSequence,
                headHash,
                firstBroken,
                detail,
                verifiedAt
        );
    }
}
