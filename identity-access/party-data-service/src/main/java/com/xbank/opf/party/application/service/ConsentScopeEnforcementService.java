package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditRecord;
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
import java.util.Optional;
import java.util.UUID;

/**
 * Fail-closed Open Finance consent scope validation, token binding enforcement, and compliance audit service.
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    private static final int DEFAULT_BALANCE_LIMIT = 50;
    private static final String BALANCES_SCOPE = "balances";

    private final ConsentRepositoryPort consentRepositoryPort;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final Clock clock;

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepositoryPort,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            Clock clock
    ) {
        this.consentRepositoryPort = Objects.requireNonNull(consentRepositoryPort, "consentRepositoryPort is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        if (accountId == null || accountId.isBlank()) {
            throw deny("MALFORMED_REQUEST", "Account id is required", consentId, BALANCES_SCOPE, null, tokenContext, interactionId);
        }
        EnforcedScopeResult enforced = enforceScope(consentId, BALANCES_SCOPE, tokenContext, interactionId);
        String normalizedAccountId = accountId.trim();
        aispDataPort.findAccountById(normalizedAccountId)
                .orElseThrow(() -> new AispAccountNotFoundException(normalizedAccountId));
        List<AispBalance> balances = aispDataPort.findBalances(normalizedAccountId, DEFAULT_BALANCE_LIMIT);
        return new EnforcedBalanceResult(enforced.auditId(), enforced.decision(), balances);
    }

    @Override
    public EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScopes,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        Instant now = clock.instant();
        ConsentTokenContext effectiveToken = tokenContext == null ? ConsentTokenContext.unauthenticated() : tokenContext;
        String safeConsentId = consentId == null ? "" : consentId.trim();
        String safeRequestedScope = requestedScopes == null ? "" : requestedScopes.trim();

        if (safeConsentId.isBlank() || safeRequestedScope.isBlank()) {
            throw deny("MALFORMED_REQUEST", "Consent id and requested scope are required",
                    safeConsentId, safeRequestedScope, null, effectiveToken, interactionId);
        }

        ConsentScope parsedScope;
        try {
            parsedScope = ConsentScope.parseRequired(safeRequestedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny("MALFORMED_REQUEST", ex.getMessage(),
                    safeConsentId, safeRequestedScope, null, effectiveToken, interactionId);
        }

        // Fail-closed token enforcement checks
        if (!effectiveToken.hasValidClientIdentity()) {
            throw deny("TOKEN_MISSING_OR_INVALID", "Authenticated TPP client token is required",
                    safeConsentId, parsedScope.asOAuthScope(), null, effectiveToken, interactionId);
        }
        if (!effectiveToken.clientBound()) {
            throw deny("TOKEN_CLIENT_UNBOUND", "Token must be sender-constrained via mTLS or DPoP binding",
                    safeConsentId, parsedScope.asOAuthScope(), null, effectiveToken, interactionId);
        }
        if (!effectiveToken.isUnexpiredAt(now)) {
            throw deny("TOKEN_EXPIRED", "Presented access token is expired or missing expiry claim",
                    safeConsentId, parsedScope.asOAuthScope(), null, effectiveToken, interactionId);
        }
        if (effectiveToken.boundConsentId() != null
                && !effectiveToken.boundConsentId().isBlank()
                && !effectiveToken.boundConsentId().trim().equals(safeConsentId)) {
            throw deny("TOKEN_CONSENT_MISMATCH",
                    "Token consent_id binding does not match target consent: " + safeConsentId,
                    safeConsentId, parsedScope.asOAuthScope(), null, effectiveToken, interactionId);
        }
        if (!effectiveToken.hasScopeFor(parsedScope)) {
            throw deny("TOKEN_SCOPE_INSUFFICIENT",
                    "Token scopes do not authorize requested consent scope: " + parsedScope.asOAuthScope(),
                    safeConsentId, parsedScope.asOAuthScope(), null, effectiveToken, interactionId);
        }

        // Consent lookup, expiry transition, status check, and scope inclusion check
        Optional<Consent> found = consentRepositoryPort.findById(safeConsentId);
        if (found.isEmpty()) {
            throw deny("CONSENT_NOT_FOUND", "Consent not found: " + safeConsentId,
                    safeConsentId, parsedScope.asOAuthScope(), null, effectiveToken, interactionId);
        }

        Consent loaded = found.get();
        Consent current = loaded.expireIfNeeded(now);
        if (!current.equals(loaded)) {
            consentRepositoryPort.save(current);
        }

        String grantedScope = current.scope().asOAuthScope();
        if (current.status() == ConsentStatus.EXPIRED) {
            throw deny("CONSENT_EXPIRED", "Consent expired; re-authentication is required",
                    safeConsentId, parsedScope.asOAuthScope(), grantedScope, effectiveToken, interactionId);
        }
        if (current.status() == ConsentStatus.REVOKED) {
            throw deny("CONSENT_REVOKED", "Consent has been revoked",
                    safeConsentId, parsedScope.asOAuthScope(), grantedScope, effectiveToken, interactionId);
        }
        if (current.status() != ConsentStatus.AUTHORISED) {
            throw deny("CONSENT_NOT_AUTHORISED", "Consent is not authorised",
                    safeConsentId, parsedScope.asOAuthScope(), grantedScope, effectiveToken, interactionId);
        }
        if (!current.scope().includes(parsedScope)) {
            throw deny("CONSENT_SCOPE_INSUFFICIENT",
                    "Requested scope '" + parsedScope.asOAuthScope()
                            + "' exceeds granted consent scope '" + grantedScope + "'",
                    safeConsentId, parsedScope.asOAuthScope(), grantedScope, effectiveToken, interactionId);
        }

        ConsentScopeEnforcementDecision decision = ConsentScopeEnforcementDecision.granted(
                safeConsentId,
                parsedScope.asOAuthScope(),
                grantedScope,
                effectiveToken.clientId(),
                normalizeInteractionId(interactionId),
                now
        );
        String auditId = "csa-" + UUID.randomUUID();
        auditPort.record(ConsentScopeAuditRecord.fromDecision(auditId, decision));
        return new EnforcedScopeResult(auditId, decision);
    }

    private ConsentScopeEnforcementException deny(
            String reasonCode,
            String message,
            String consentId,
            String requestedScope,
            String grantedScope,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        ConsentScopeEnforcementDecision decision = ConsentScopeEnforcementDecision.denied(
                reasonCode,
                consentId,
                requestedScope,
                grantedScope,
                tokenContext == null ? null : tokenContext.clientId(),
                normalizeInteractionId(interactionId),
                clock.instant()
        );
        String auditId = "csa-" + UUID.randomUUID();
        auditPort.record(ConsentScopeAuditRecord.fromDecision(auditId, decision));
        return new ConsentScopeEnforcementException(reasonCode, message, auditId);
    }

    private static String normalizeInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }
}
