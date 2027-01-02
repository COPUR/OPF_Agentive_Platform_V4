package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.DownstreamRecoveryStatus;
import java.util.List;

/**
 * Inbound use case for Open Finance consent scope validation, fail-closed token enforcement,
 * optimistic concurrency control, atomic revocation, transient failure recovery, and tamper-evident
 * audit trail inspection (OPF-134, OPF-139, OPF-145).
 */
public interface EnforceConsentScopeUseCase {

    record EnforcedScopeResult(
            ConsentScopeEnforcementDecision decision,
            ConsentScopeAuditEntry auditEntry,
            long consentVersion
    ) {
    }

    record EnforcedBalanceResult(
            ConsentScopeEnforcementDecision decision,
            List<AispBalance> balances,
            ConsentScopeAuditEntry auditEntry,
            long consentVersion
    ) {
    }

    record RevocationResult(
            String consentId,
            ConsentStatus status,
            long consentVersion,
            ConsentScopeAuditEntry auditEntry
    ) {
    }

    default EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return enforceScope(consentId, requestedScope, tokenContext, interactionId, null);
    }

    EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    );

    default EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return enforceAndReadBalances(consentId, accountId, tokenContext, interactionId, null);
    }

    EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    );

    RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId
    );

    List<ConsentScopeAuditEntry> getAuditTrail(String consentId);

    boolean verifyAuditIntegrity();

    DownstreamRecoveryStatus getRecoveryStatus(String dependencyName);

    List<DownstreamRecoveryStatus> getAllRecoveryStatuses();
}
