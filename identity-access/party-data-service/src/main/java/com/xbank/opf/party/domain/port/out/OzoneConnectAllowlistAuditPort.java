package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectEnvironment;
import java.time.Instant;
import java.util.List;

/**
 * Append-only SHA-256 hash-chained compliance audit port for Ozone Connect IP allowlist evaluations (OPF-141).
 */
public interface OzoneConnectAllowlistAuditPort {

    OzoneConnectAllowlistAuditRecord append(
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
    );

    List<OzoneConnectAllowlistAuditRecord> findRecent(int maxItems);

    List<OzoneConnectAllowlistAuditRecord> findAll();

    String headHash();

    boolean verifyChainIntegrity();
}
