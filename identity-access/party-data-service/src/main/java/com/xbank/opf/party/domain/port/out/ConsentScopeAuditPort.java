package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Outbound port providing append-only, anchored bounded hash-chained compliance audit trail
 * persistence, filtered cursor pagination, and tamper-pinpointing cryptographic verification
 * (OPF-134 / OPF-152).
 */
public interface ConsentScopeAuditPort {

    ConsentScopeAuditEntry append(
            String auditId,
            String consentId,
            String clientId,
            String interactionId,
            ConsentScopeEnforcementDecision.Outcome outcome,
            String reasonCode,
            String requestedScope,
            String grantedScope,
            Instant recordedAt
    );

    List<ConsentScopeAuditEntry> findByConsentId(String consentId);

    List<ConsentScopeAuditEntry> findAll();

    boolean verifyChainIntegrity();

    default int retainedSize() {
        return findAll().size();
    }

    default ConsentScopeAuditPage query(ConsentScopeAuditQuery criteria, Instant now) {
        Objects.requireNonNull(criteria, "criteria is required");
        Objects.requireNonNull(now, "now is required");
        List<ConsentScopeAuditEntry> scoped = findByConsentId(criteria.consentId());
        List<ConsentScopeAuditEntry> matched = new ArrayList<>();
        for (ConsentScopeAuditEntry entry : scoped) {
            if (criteria.outcome() != null && entry.outcome() != criteria.outcome()) {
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
        List<ConsentScopeAuditEntry> pageEntries = truncated ? matched.subList(0, criteria.limit()) : matched;
        List<ConsentScopeAuditEntry> all = findAll();
        long headSeq = all.isEmpty() ? 0L : all.get(all.size() - 1).sequence();
        String headHash = all.isEmpty() ? ConsentScopeAuditEntry.GENESIS_HASH : all.get(all.size() - 1).entryHash();
        return new ConsentScopeAuditPage(
                criteria.consentId(),
                verifyChainIntegrity(),
                0L,
                ConsentScopeAuditEntry.GENESIS_HASH,
                headSeq,
                headHash,
                totalMatching,
                truncated,
                pageEntries
        );
    }

    default ConsentScopeAuditVerificationReport verifyIntegrityReport(String consentId, Instant verifiedAt) {
        Objects.requireNonNull(verifiedAt, "verifiedAt is required");
        List<ConsentScopeAuditEntry> all = findAll();
        String expectedPrevious = ConsentScopeAuditEntry.GENESIS_HASH;
        long expectedSeq = 1L;
        boolean verified = true;
        Long firstBroken = null;
        String detail = "";
        long consentCount = 0L;
        long grantedCount = 0L;
        long deniedCount = 0L;

        for (ConsentScopeAuditEntry entry : all) {
            boolean matchesConsent = consentId == null || consentId.isBlank() || Objects.equals(consentId, entry.consentId());
            if (matchesConsent) {
                consentCount++;
                if (entry.outcome() == ConsentScopeEnforcementDecision.Outcome.GRANTED) {
                    grantedCount++;
                } else {
                    deniedCount++;
                }
            }
            if (verified) {
                if (entry.sequence() != expectedSeq) {
                    verified = false;
                    firstBroken = entry.sequence();
                    detail = "Discontinuous audit sequence: expected " + expectedSeq + " but found " + entry.sequence();
                } else if (!entry.verifyIntegrity(expectedPrevious)) {
                    verified = false;
                    firstBroken = entry.sequence();
                    detail = "SHA-256 hash chain mismatch at sequence " + entry.sequence();
                } else {
                    expectedPrevious = entry.entryHash();
                    expectedSeq++;
                }
            }
        }
        long headSeq = all.isEmpty() ? 0L : all.get(all.size() - 1).sequence();
        String headHash = all.isEmpty() ? ConsentScopeAuditEntry.GENESIS_HASH : all.get(all.size() - 1).entryHash();
        return new ConsentScopeAuditVerificationReport(
                consentId,
                verified,
                all.size(),
                consentCount,
                grantedCount,
                deniedCount,
                0L,
                ConsentScopeAuditEntry.GENESIS_HASH,
                headSeq,
                headHash,
                firstBroken,
                detail,
                verifiedAt
        );
    }
}
