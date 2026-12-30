package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Single-domain hexagonal application service validating Open Finance consent scopes fail-closed,
 * serializing per-consent critical sections with bounded striped locks and optimistic CAS versioning,
 * and appending every granted or denied transition into a tamper-evident hash-chained audit trail (OPF-134, OPF-139).
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    private static final int LOCK_STRIPES = 64;

    private final ConsentRepositoryPort consentRepository;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final Clock clock;
    private final ReentrantLock[] consentLocks;

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            Clock clock
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        this.consentLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.consentLocks[i] = new ReentrantLock();
        }
    }

    @Override
    public EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        Instant now = clock.instant();
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedScope = trimOrNull(requestedScope);

        validateTokenPreconditions(trimmedConsentId, clientId, interactionId, trimmedScope, tokenContext, now);
        if (trimmedConsentId == null || trimmedScope == null) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and requested scope are required", now);
        }
        validateTokenConsentBinding(trimmedConsentId, clientId, interactionId, trimmedScope, tokenContext, now);

        ConsentScope parsedRequested;
        try {
            parsedRequested = ConsentScope.parseRequired(trimmedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", ex.getMessage(), now);
        }

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
            if (consent == null) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                        "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId, now);
            }

            Consent refreshed = consent.expireIfNeeded(now);
            if (!refreshed.equals(consent) && !consentRepository.compareAndSet(refreshed, consent.version())) {
                long actualVersion = consentRepository.findById(trimmedConsentId)
                        .map(Consent::version)
                        .orElse(consent.version());
                throw denyConflict(trimmedConsentId, clientId, interactionId, trimmedScope,
                        consent.scope().asOAuthScope(), "CONSENT_CONCURRENCY_CONFLICT",
                        "Concurrent consent state modification detected during expiry evaluation",
                        consent.version(), actualVersion, now);
            }

            String grantedScope = refreshed.scope().asOAuthScope();
            if (expectedVersion != null && refreshed.version() != expectedVersion) {
                throw denyConflict(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_VERSION_CONFLICT",
                        "Stale consent version: expected " + expectedVersion + " but current is " + refreshed.version(),
                        expectedVersion, refreshed.version(), now);
            }

            if (refreshed.status() == ConsentStatus.EXPIRED) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_EXPIRED", "Consent has expired; re-authentication is required", now);
            }
            if (refreshed.status() == ConsentStatus.REVOKED) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_REVOKED", "Consent has been revoked", now);
            }
            if (refreshed.status() != ConsentStatus.AUTHORISED) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_NOT_AUTHORISED", "Consent is not authorised", now);
            }
            if (!refreshed.scope().includes(parsedRequested)) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_SCOPE_INSUFFICIENT", "Requested scope exceeds authorised consent scope", now);
            }
            if (!tokenContext.hasScope(trimmedScope)) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "TOKEN_SCOPE_INSUFFICIENT", "Access token does not include requested scope", now);
            }

            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = auditPort.append(
                    auditId,
                    trimmedConsentId,
                    clientId,
                    interactionId,
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_SCOPE_GRANTED",
                    trimmedScope,
                    grantedScope,
                    now
            );
            ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_SCOPE_GRANTED",
                    trimmedConsentId,
                    trimmedScope,
                    grantedScope,
                    clientId,
                    interactionId,
                    now
            );
            return new EnforcedScopeResult(decision, entry, refreshed.version());
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        EnforcedScopeResult enforced = enforceScope(consentId, "balances", tokenContext, interactionId, expectedVersion);
        List<AispBalance> balances = aispDataPort.findBalances(accountId, 50);
        if (balances.isEmpty()) {
            throw new AispAccountNotFoundException("Account balances not found for account: " + accountId);
        }
        return new EnforcedBalanceResult(enforced.decision(), balances, enforced.auditEntry(), enforced.consentVersion());
    }

    @Override
    public RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        Instant now = clock.instant();
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);

        validateTokenPreconditions(trimmedConsentId, clientId, interactionId, "revoke", tokenContext, now);
        if (trimmedConsentId == null) {
            throw deny(null, clientId, interactionId, "revoke", null,
                    "INVALID_SCOPE_REQUEST", "Consent ID is required for revocation", now);
        }
        validateTokenConsentBinding(trimmedConsentId, clientId, interactionId, "revoke", tokenContext, now);

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
            if (consent == null) {
                throw deny(trimmedConsentId, clientId, interactionId, "revoke", null,
                        "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId, now);
            }
            String grantedScope = consent.scope().asOAuthScope();
            if (consent.status() == ConsentStatus.REVOKED) {
                throw deny(trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_REVOKED", "Consent has already been revoked", now);
            }
            if (expectedVersion != null && consent.version() != expectedVersion) {
                throw denyConflict(trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_VERSION_CONFLICT",
                        "Stale consent version for revocation: expected " + expectedVersion + " but current is " + consent.version(),
                        expectedVersion, consent.version(), now);
            }

            Consent revoked = consent.revoke(now);
            if (!consentRepository.compareAndSet(revoked, consent.version())) {
                long actualVersion = consentRepository.findById(trimmedConsentId)
                        .map(Consent::version)
                        .orElse(consent.version());
                throw denyConflict(trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_CONCURRENCY_CONFLICT",
                        "Concurrent consent modification detected during revocation",
                        consent.version(), actualVersion, now);
            }

            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = auditPort.append(
                    auditId,
                    trimmedConsentId,
                    clientId,
                    interactionId,
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_REVOKED_ATOMIC",
                    "revoke",
                    grantedScope,
                    now
            );
            return new RevocationResult(trimmedConsentId, revoked.status(), revoked.version(), entry);
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public List<ConsentScopeAuditEntry> getAuditTrail(String consentId) {
        return auditPort.findByConsentId(consentId);
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    private void validateTokenPreconditions(
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            Instant now
    ) {
        if (tokenContext == null || !tokenContext.authenticated()) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_UNAUTHENTICATED", "Authenticated OAuth2 token is required", now);
        }
        if (!tokenContext.clientBound()) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_NOT_CLIENT_BOUND", "Sender-constrained token binding (mTLS/DPoP) is required", now);
        }
        if (tokenContext.isExpiredAt(now)) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_EXPIRED", "Access token has expired", now);
        }
    }

    private void validateTokenConsentBinding(
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            Instant now
    ) {
        if (tokenContext.boundConsentId() == null || !trimmedConsentId.equals(tokenContext.boundConsentId().trim())) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_CONSENT_MISMATCH", "Access token consent_id claim does not match target consent", now);
        }
    }

    private ReentrantLock lockFor(String consentId) {
        return consentLocks[Math.floorMod(consentId.hashCode(), LOCK_STRIPES)];
    }

    private ConsentScopeEnforcementException deny(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
                auditId,
                consentId,
                clientId,
                interactionId,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                requestedScope,
                grantedScope,
                now
        );
        return new ConsentScopeEnforcementException(reasonCode, message, auditId, entry.entryHash());
    }

    private ConsentScopeConcurrencyConflictException denyConflict(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            long expectedVersion,
            long actualVersion,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
                auditId,
                consentId,
                clientId,
                interactionId,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                requestedScope,
                grantedScope,
                now
        );
        return new ConsentScopeConcurrencyConflictException(
                reasonCode, message, auditId, entry.entryHash(), expectedVersion, actualVersion);
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
