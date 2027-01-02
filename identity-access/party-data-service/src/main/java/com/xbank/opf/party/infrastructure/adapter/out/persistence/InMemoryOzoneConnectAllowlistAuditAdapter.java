package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectEnvironment;
import com.xbank.opf.party.domain.port.out.OzoneConnectAllowlistAuditPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Thread-safe bounded append-only SHA-256 hash-chained audit adapter for Ozone Connect IP allowlist evaluations (OPF-141).
 */
@Component
public class InMemoryOzoneConnectAllowlistAuditAdapter implements OzoneConnectAllowlistAuditPort {

    private final List<OzoneConnectAllowlistAuditRecord> ledger = new ArrayList<>();

    @Override
    public synchronized OzoneConnectAllowlistAuditRecord append(
            String auditId,
            OzoneConnectEnvironment environment,
            String realSourceIp,
            boolean forwardedHeaderIgnored,
            String httpMethod,
            String requestPath,
            boolean mtlsPresented,
            OzoneConnectAllowlistAuditRecord.Outcome outcome,
            String reasonCode,
            String interactionId,
            Instant recordedAt
    ) {
        long nextSeq = ledger.size() + 1L;
        String prevHash = ledger.isEmpty()
                ? OzoneConnectAllowlistAuditRecord.GENESIS_HASH
                : ledger.get(ledger.size() - 1).entryHash();
        OzoneConnectAllowlistAuditRecord entry = OzoneConnectAllowlistAuditRecord.create(
                nextSeq,
                auditId,
                environment,
                realSourceIp,
                forwardedHeaderIgnored,
                httpMethod,
                requestPath,
                mtlsPresented,
                outcome,
                reasonCode,
                interactionId,
                prevHash,
                recordedAt
        );
        ledger.add(entry);
        return entry;
    }

    @Override
    public synchronized List<OzoneConnectAllowlistAuditRecord> findRecent(int maxItems) {
        if (maxItems <= 0 || ledger.isEmpty()) {
            return List.of();
        }
        int start = Math.max(0, ledger.size() - maxItems);
        return List.copyOf(ledger.subList(start, ledger.size()));
    }

    @Override
    public synchronized List<OzoneConnectAllowlistAuditRecord> findAll() {
        return List.copyOf(ledger);
    }

    @Override
    public synchronized String headHash() {
        return ledger.isEmpty()
                ? OzoneConnectAllowlistAuditRecord.GENESIS_HASH
                : ledger.get(ledger.size() - 1).entryHash();
    }

    @Override
    public synchronized boolean verifyChainIntegrity() {
        String expectedPrev = OzoneConnectAllowlistAuditRecord.GENESIS_HASH;
        long expectedSeq = 1L;
        for (OzoneConnectAllowlistAuditRecord record : ledger) {
            if (record.sequence() != expectedSeq || !record.verifyIntegrity(expectedPrev)) {
                return false;
            }
            expectedPrev = record.entryHash();
            expectedSeq++;
        }
        return true;
    }
}
