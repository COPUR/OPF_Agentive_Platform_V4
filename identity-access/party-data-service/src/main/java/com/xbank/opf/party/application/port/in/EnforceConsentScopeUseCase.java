package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import java.util.List;

/**
 * Inbound use case for Open Finance consent scope validation, fail-closed token enforcement,
 * and tamper-evident audit trail inspection (OPF-134).
 */
public interface EnforceConsentScopeUseCase {

    record EnforcedScopeResult(
            ConsentScopeEnforcementDecision decision,
            ConsentScopeAuditEntry auditEntry
    ) {
    }

    record EnforcedBalanceResult(
            ConsentScopeEnforcementDecision decision,
            List<AispBalance> balances,
            ConsentScopeAuditEntry auditEntry
    ) {
    }

    EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId
    );

    EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    );

    List<ConsentScopeAuditEntry> getAuditTrail(String consentId);

    boolean verifyAuditIntegrity();
}
