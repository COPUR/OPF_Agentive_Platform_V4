package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import java.util.List;

/**
 * Inbound use case for Open Finance consent scope validation and fail-closed token enforcement (OPF-86).
 */
public interface EnforceConsentScopeUseCase {

    EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    );

    EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScopes,
            ConsentTokenContext tokenContext,
            String interactionId
    );

    record EnforcedScopeResult(
            String auditId,
            ConsentScopeEnforcementDecision decision
    ) {
    }

    record EnforcedBalanceResult(
            String auditId,
            ConsentScopeEnforcementDecision decision,
            List<AispBalance> balances
    ) {
    }
}
