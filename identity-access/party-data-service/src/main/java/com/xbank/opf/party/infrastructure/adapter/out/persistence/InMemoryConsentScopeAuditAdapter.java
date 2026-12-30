package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe append-only compliance audit adapter maintaining a monotonic SHA-256 hash chain (OPF-134).
 */
@Repository
public class InMemoryConsentScopeAuditAdapter implements ConsentScopeAuditPort {

    private final List<ConsentScopeAuditEntry> chain = new ArrayList<>();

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
        long nextSeq = chain.size() + 1L;
        String previousHash = chain.isEmpty()
                ? ConsentScopeAuditEntry.GENESIS_HASH
                : chain.get(chain.size() - 1).entryHash();
        ConsentScopeAuditEntry entry = ConsentScopeAuditEntry.create(
                nextSeq,
                auditId,
                consentId,
                clientId,
                interactionId,
                outcome,
                reasonCode,
                requestedScope,
                grantedScope,
                previousHash,
                recordedAt
        );
        chain.add(entry);
        return entry;
    }

    @Override
    public synchronized List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
        return chain.stream()
                .filter(e -> Objects.equals(consentId, e.consentId()))
                .toList();
    }

    @Override
    public synchronized List<ConsentScopeAuditEntry> findAll() {
        return List.copyOf(chain);
    }

    @Override
    public synchronized boolean verifyChainIntegrity() {
        String expectedPrevious = ConsentScopeAuditEntry.GENESIS_HASH;
        long expectedSeq = 1L;
        for (ConsentScopeAuditEntry entry : chain) {
            if (entry.sequence() != expectedSeq || !entry.verifyIntegrity(expectedPrevious)) {
                return false;
            }
            expectedPrevious = entry.entryHash();
            expectedSeq++;
        }
        return true;
    }
}
