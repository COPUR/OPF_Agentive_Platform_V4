package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-safe append-only compliance audit adapter maintaining an anchored bounded monotonic
 * SHA-256 hash chain with O(1) per-consent and per-idempotency-key indexes, filtered cursor
 * pagination, and zero filesystem I/O (OPF-131 / OPF-136 / OPF-153).
 */
public class InMemoryPaymentConsentBindingAuditAdapter implements PaymentConsentBindingAuditPort {

    public static final int DEFAULT_MAX_ENTRIES = 10_000;
    public static final int HARD_MAX_ENTRIES = 100_000;

    private final int maxEntries;
    private final Deque<PaymentConsentBindingAuditRecord> chain = new ArrayDeque<>();
    private final Map<String, Deque<PaymentConsentBindingAuditRecord>> byConsentId = new HashMap<>();
    private final Map<String, Deque<PaymentConsentBindingAuditRecord>> byIdempotencyKey = new HashMap<>();

    private long nextSequence = 1L;
    private long anchorSequence = 0L;
    private String anchorPreviousHash = PaymentConsentBindingAuditRecord.GENESIS_HASH;
    private long headSequence = 0L;
    private String headHash = PaymentConsentBindingAuditRecord.GENESIS_HASH;

    public InMemoryPaymentConsentBindingAuditAdapter() {
        this(DEFAULT_MAX_ENTRIES);
    }

    public InMemoryPaymentConsentBindingAuditAdapter(int maxEntries) {
        if (maxEntries < 1 || maxEntries > HARD_MAX_ENTRIES) {
            throw new IllegalArgumentException(
                    "maxEntries must be between 1 and " + HARD_MAX_ENTRIES);
        }
        this.maxEntries = maxEntries;
    }

    @Override
    public synchronized PaymentConsentBindingAuditRecord append(
            String auditId,
            String consentId,
            String paymentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            PaymentConsentBindingAuditRecord.Outcome outcome,
            String fromState,
            String toState,
            String reasonCode,
            String payloadFingerprint,
            Instant recordedAt
    ) {
        long seq = nextSequence++;
        PaymentConsentBindingAuditRecord entry = PaymentConsentBindingAuditRecord.create(
                seq,
                auditId,
                consentId,
                paymentId,
                idempotencyKey,
                clientId,
                interactionId,
                outcome,
                fromState,
                toState,
                reasonCode,
                payloadFingerprint,
                headHash,
                recordedAt
        );
        enqueue(entry);
        return entry;
    }

    @Override
    public synchronized PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
        Objects.requireNonNull(entry, "audit entry is required");
        nextSequence = Math.max(nextSequence, entry.sequence() + 1L);
        enqueue(entry);
        return entry;
    }

    private void enqueue(PaymentConsentBindingAuditRecord entry) {
        chain.addLast(entry);
        if (entry.consentId() != null) {
            byConsentId.computeIfAbsent(entry.consentId(), ignored -> new ArrayDeque<>()).addLast(entry);
        }
        if (entry.idempotencyKey() != null) {
            byIdempotencyKey.computeIfAbsent(entry.idempotencyKey(), ignored -> new ArrayDeque<>()).addLast(entry);
        }
        headSequence = entry.sequence();
        headHash = entry.entryHash();

        while (chain.size() > maxEntries) {
            PaymentConsentBindingAuditRecord evicted = chain.removeFirst();
            anchorSequence = evicted.sequence();
            anchorPreviousHash = evicted.entryHash();
            if (evicted.consentId() != null) {
                Deque<PaymentConsentBindingAuditRecord> cBucket = byConsentId.get(evicted.consentId());
                if (cBucket != null) {
                    cBucket.pollFirst();
                    if (cBucket.isEmpty()) {
                        byConsentId.remove(evicted.consentId());
                    }
                }
            }
            if (evicted.idempotencyKey() != null) {
                Deque<PaymentConsentBindingAuditRecord> kBucket = byIdempotencyKey.get(evicted.idempotencyKey());
                if (kBucket != null) {
                    kBucket.pollFirst();
                    if (kBucket.isEmpty()) {
                        byIdempotencyKey.remove(evicted.idempotencyKey());
                    }
                }
            }
        }
    }

    @Override
    public synchronized List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
        if (consentId == null) {
            return List.of();
        }
        Deque<PaymentConsentBindingAuditRecord> bucket = byConsentId.get(consentId);
        return bucket == null ? List.of() : List.copyOf(bucket);
    }

    @Override
    public synchronized List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null) {
            return List.of();
        }
        Deque<PaymentConsentBindingAuditRecord> bucket = byIdempotencyKey.get(idempotencyKey);
        return bucket == null ? List.of() : List.copyOf(bucket);
    }

    @Override
    public synchronized List<PaymentConsentBindingAuditRecord> findAll() {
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
    public synchronized PaymentBindingAuditPage query(PaymentBindingAuditQuery criteria, Instant now) {
        Objects.requireNonNull(criteria, "criteria is required");
        Objects.requireNonNull(now, "now is required");
        Deque<PaymentConsentBindingAuditRecord> bucket = byConsentId.get(criteria.consentId());
        List<PaymentConsentBindingAuditRecord> pageEntries = new ArrayList<>();
        int totalMatching = 0;
        if (bucket != null) {
            for (PaymentConsentBindingAuditRecord entry : bucket) {
                if (criteria.outcome() != null && entry.outcome() != criteria.outcome()) {
                    continue;
                }
                if (criteria.idempotencyKey() != null
                        && !criteria.idempotencyKey().equals(entry.idempotencyKey())) {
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
        return new PaymentBindingAuditPage(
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
    public synchronized PaymentBindingAuditVerificationReport verifyIntegrityReport(
            String consentId,
            Instant verifiedAt
    ) {
        Objects.requireNonNull(verifiedAt, "verifiedAt is required");
        return verifyLocked(consentId, verifiedAt);
    }

    private PaymentBindingAuditVerificationReport verifyLocked(String consentId, Instant verifiedAt) {
        String expectedPrevious = anchorPreviousHash;
        long expectedSeq = anchorSequence + 1L;
        boolean verified = true;
        Long firstBroken = null;
        String detail = "";
        long consentCount = 0L;
        long grantedCount = 0L;
        long replayCount = 0L;
        long deniedCount = 0L;

        for (PaymentConsentBindingAuditRecord entry : chain) {
            boolean matchesConsent = consentId == null || consentId.isBlank()
                    || Objects.equals(consentId, entry.consentId());
            if (matchesConsent) {
                consentCount++;
                switch (entry.outcome()) {
                    case GRANTED -> grantedCount++;
                    case IDEMPOTENT_REPLAY -> replayCount++;
                    case DENIED -> deniedCount++;
                }
            }
            if (verified) {
                if (entry.sequence() != expectedSeq || !entry.verifyIntegrity(expectedPrevious)) {
                    verified = false;
                    firstBroken = entry.sequence();
                    detail = "SHA-256 payment audit hash chain integrity violation at sequence " + entry.sequence();
                } else {
                    expectedPrevious = entry.entryHash();
                    expectedSeq++;
                }
            }
        }

        return new PaymentBindingAuditVerificationReport(
                consentId,
                verified,
                chain.size(),
                consentCount,
                grantedCount,
                replayCount,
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
