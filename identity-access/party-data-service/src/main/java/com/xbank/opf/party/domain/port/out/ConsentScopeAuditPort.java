package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import java.time.Instant;
import java.util.List;

/**
 * Outbound port providing append-only, hash-chained compliance audit trail persistence and verification (OPF-134).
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
}
