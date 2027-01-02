package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Outbound port for recording, querying, and cryptographically verifying anchored bounded
 * SHA-256 hash-chained Open Finance payment consent binding audit trails (OPF-131 / OPF-136 / OPF-153).
 */
public interface PaymentConsentBindingAuditPort {

    PaymentConsentBindingAuditRecord append(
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
    );

    PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry);

    List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId);

    List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey);

    List<PaymentConsentBindingAuditRecord> findAll();

    boolean verifyChainIntegrity();

    default int retainedSize() {
        return findAll().size();
    }

    default PaymentBindingAuditPage query(PaymentBindingAuditQuery criteria, Instant now) {
        Objects.requireNonNull(criteria, "criteria is required");
        Objects.requireNonNull(now, "now is required");
        List<PaymentConsentBindingAuditRecord> scoped = findByConsentId(criteria.consentId());
        List<PaymentConsentBindingAuditRecord> matched = new ArrayList<>();
        for (PaymentConsentBindingAuditRecord entry : scoped) {
            if (criteria.outcome() != null && entry.outcome() != criteria.outcome()) {
                continue;
            }
            if (criteria.idempotencyKey() != null && !criteria.idempotencyKey().equals(entry.idempotencyKey())) {
                continue;
            }
            if (criteria.interactionId() != null && !criteria.interactionId().equals(entry.interactionId())) {
                continue;
            }
            if (criteria.afterSequence() != null && entry.sequence() <= criteria.afterSequence()) {
                continue;
            }
            matched.add(entry);
        }
        int totalMatching = matched.size();
        boolean truncated = totalMatching > criteria.limit();
        List<PaymentConsentBindingAuditRecord> pageEntries = truncated ? matched.subList(0, criteria.limit()) : matched;
        List<PaymentConsentBindingAuditRecord> all = findAll();
        long headSeq = all.isEmpty() ? 0L : all.get(all.size() - 1).sequence();
        String headHash = all.isEmpty() ? PaymentConsentBindingAuditRecord.GENESIS_HASH : all.get(all.size() - 1).entryHash();
        return new PaymentBindingAuditPage(
                criteria.consentId(),
                verifyChainIntegrity(),
                0L,
                PaymentConsentBindingAuditRecord.GENESIS_HASH,
                headSeq,
                headHash,
                totalMatching,
                truncated,
                pageEntries
        );
    }

    default PaymentBindingAuditVerificationReport verifyIntegrityReport(String consentId, Instant verifiedAt) {
        Objects.requireNonNull(verifiedAt, "verifiedAt is required");
        List<PaymentConsentBindingAuditRecord> all = findAll();
        String expectedPrevious = PaymentConsentBindingAuditRecord.GENESIS_HASH;
        long expectedSeq = 1L;
        boolean verified = true;
        Long firstBroken = null;
        String detail = "";
        long consentCount = 0L;
        long grantedCount = 0L;
        long replayCount = 0L;
        long deniedCount = 0L;

        for (PaymentConsentBindingAuditRecord entry : all) {
            boolean matchesConsent = consentId == null || consentId.isBlank() || Objects.equals(consentId, entry.consentId());
            if (matchesConsent) {
                consentCount++;
                switch (entry.outcome()) {
                    case GRANTED -> grantedCount++;
                    case IDEMPOTENT_REPLAY -> replayCount++;
                    case DENIED -> deniedCount++;
                }
            }
            if (verified) {
                if (entry.sequence() != expectedSeq) {
                    verified = false;
                    firstBroken = entry.sequence();
                    detail = "Discontinuous payment audit sequence: expected " + expectedSeq + " but found " + entry.sequence();
                } else if (!entry.verifyIntegrity(expectedPrevious)) {
                    verified = false;
                    firstBroken = entry.sequence();
                    detail = "SHA-256 payment audit hash chain mismatch at sequence " + entry.sequence();
                } else {
                    expectedPrevious = entry.entryHash();
                    expectedSeq++;
                }
            }
        }
        long headSeq = all.isEmpty() ? 0L : all.get(all.size() - 1).sequence();
        String headHash = all.isEmpty() ? PaymentConsentBindingAuditRecord.GENESIS_HASH : all.get(all.size() - 1).entryHash();
        return new PaymentBindingAuditVerificationReport(
                consentId,
                verified,
                all.size(),
                consentCount,
                grantedCount,
                replayCount,
                deniedCount,
                0L,
                PaymentConsentBindingAuditRecord.GENESIS_HASH,
                headSeq,
                headHash,
                firstBroken,
                detail,
                verifiedAt
        );
    }
}
