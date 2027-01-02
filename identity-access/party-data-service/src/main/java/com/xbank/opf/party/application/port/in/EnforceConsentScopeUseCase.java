package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import java.util.List;
import java.util.Optional;

/**
 * Inbound use case for Open Finance consent scope validation, fail-closed token enforcement,
 * optimistic concurrency control, atomic revocation, tamper-evident audit trail inspection,
 * operational observability diagnostics, and client-scoped idempotency (OPF-134, OPF-139, OPF-147, OPF-149).
 */
public interface EnforceConsentScopeUseCase {

    record EnforcedScopeResult(
            ConsentScopeEnforcementDecision decision,
            ConsentScopeAuditEntry auditEntry,
            long consentVersion,
            boolean idempotentReplay,
            String idempotencyKey,
            String originalAuditId
    ) {
        public EnforcedScopeResult(
                ConsentScopeEnforcementDecision decision,
                ConsentScopeAuditEntry auditEntry,
                long consentVersion
        ) {
            this(decision, auditEntry, consentVersion, false, null, auditEntry == null ? null : auditEntry.auditId());
        }
    }

    record EnforcedBalanceResult(
            ConsentScopeEnforcementDecision decision,
            List<AispBalance> balances,
            ConsentScopeAuditEntry auditEntry,
            long consentVersion,
            boolean idempotentReplay,
            String idempotencyKey,
            String originalAuditId
    ) {
        public EnforcedBalanceResult(
                ConsentScopeEnforcementDecision decision,
                List<AispBalance> balances,
                ConsentScopeAuditEntry auditEntry,
                long consentVersion
        ) {
            this(
                    decision,
                    balances,
                    auditEntry,
                    consentVersion,
                    false,
                    null,
                    auditEntry == null ? null : auditEntry.auditId()
            );
        }
    }

    record RevocationResult(
            String consentId,
            ConsentStatus status,
            long consentVersion,
            ConsentScopeAuditEntry auditEntry,
            boolean idempotentReplay,
            String idempotencyKey,
            String originalAuditId
    ) {
        public RevocationResult(
                String consentId,
                ConsentStatus status,
                long consentVersion,
                ConsentScopeAuditEntry auditEntry
        ) {
            this(
                    consentId,
                    status,
                    consentVersion,
                    auditEntry,
                    false,
                    null,
                    auditEntry == null ? null : auditEntry.auditId()
            );
        }
    }

    default EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return enforceScope(consentId, requestedScope, tokenContext, interactionId, null, null, null);
    }

    default EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        return enforceScope(consentId, requestedScope, tokenContext, interactionId, expectedVersion, null, null);
    }

    default EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent
    ) {
        return enforceScope(consentId, requestedScope, tokenContext, interactionId, expectedVersion, traceparent, null);
    }

    EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent,
            String idempotencyKey
    );

    default EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return enforceAndReadBalances(consentId, accountId, tokenContext, interactionId, null, null, null);
    }

    default EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        return enforceAndReadBalances(consentId, accountId, tokenContext, interactionId, expectedVersion, null, null);
    }

    default EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent
    ) {
        return enforceAndReadBalances(
                consentId, accountId, tokenContext, interactionId, expectedVersion, traceparent, null);
    }

    EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent,
            String idempotencyKey
    );

    default RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        return revokeConsent(consentId, expectedVersion, tokenContext, interactionId, null, null);
    }

    default RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId,
            String traceparent
    ) {
        return revokeConsent(consentId, expectedVersion, tokenContext, interactionId, traceparent, null);
    }

    RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId,
            String traceparent,
            String idempotencyKey
    );

    Optional<ConsentScopeIdempotencyRecord> getIdempotencyRecord(
            String consentId,
            String idempotencyKey,
            ConsentTokenContext tokenContext
    );

    List<ConsentScopeAuditEntry> getAuditTrail(String consentId);

    default ConsentScopeAuditPage queryAuditTrail(ConsentScopeAuditQuery query) {
        return queryAuditTrail(query, null);
    }

    ConsentScopeAuditPage queryAuditTrail(ConsentScopeAuditQuery query, String traceparent);

    default ConsentScopeAuditVerificationReport verifyAuditTrail(String consentId) {
        return verifyAuditTrail(consentId, null);
    }

    ConsentScopeAuditVerificationReport verifyAuditTrail(String consentId, String traceparent);

    default int maxAuditQueryItems() {
        return ConsentScopeAuditQuery.DEFAULT_LIMIT;
    }

    boolean verifyAuditIntegrity();

    ConsentObservabilitySnapshot getObservabilityDiagnostics();

    List<ConsentScopeTelemetryEvent> getRecentFailures(String consentId, int maxItems);
}
