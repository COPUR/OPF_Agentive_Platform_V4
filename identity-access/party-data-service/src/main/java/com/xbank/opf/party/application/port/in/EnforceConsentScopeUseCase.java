package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import java.util.List;

/**
 * Inbound use case for Open Finance consent scope validation, fail-closed token enforcement,
 * optimistic concurrency control, atomic revocation, tamper-evident audit trail inspection,
 * and operational observability diagnostics (OPF-134, OPF-139, OPF-147).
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
        return enforceScope(consentId, requestedScope, tokenContext, interactionId, null, null);
    }

    default EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        return enforceScope(consentId, requestedScope, tokenContext, interactionId, expectedVersion, null);
    }

    EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent
    );

    default EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return enforceAndReadBalances(consentId, accountId, tokenContext, interactionId, null, null);
    }

    default EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        return enforceAndReadBalances(consentId, accountId, tokenContext, interactionId, expectedVersion, null);
    }

    EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent
    );

    default RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return revokeConsent(consentId, expectedVersion, tokenContext, interactionId, null);
    }

    RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId,
            String traceparent
    );

    List<ConsentScopeAuditEntry> getAuditTrail(String consentId);

    boolean verifyAuditIntegrity();

    ConsentObservabilitySnapshot getObservabilityDiagnostics();

    List<ConsentScopeTelemetryEvent> getRecentFailures(String consentId, int maxItems);
}
