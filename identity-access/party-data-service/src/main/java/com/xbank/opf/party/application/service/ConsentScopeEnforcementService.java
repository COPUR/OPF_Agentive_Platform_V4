package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeInputValidationException;
import com.xbank.opf.party.domain.model.ConsentScopeInputValidator;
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
 * Single-domain hexagonal application service validating Open Finance consent scopes fail-closed
 * and appending every granted or denied transition into a tamper-evident hash-chained audit trail (OPF-134).
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    private final ConsentRepositoryPort consentRepository;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final Clock clock;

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
    }

    @Override
    public EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        Instant now = clock.instant();
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedScope = trimOrNull(requestedScope);

        Optional<ConsentScopeInputValidator.ValidationFailure> interactionFailure =
                ConsentScopeInputValidator.validateInteractionId(interactionId);
        if (interactionFailure.isPresent()) {
            throw denyValidation(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    interactionFailure.get(), now);
        }

        if (tokenContext == null || !tokenContext.authenticated()) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_UNAUTHENTICATED", "Authenticated OAuth2 token is required", now);
        }
        Optional<ConsentScopeInputValidator.ValidationFailure> clientFailure =
                ConsentScopeInputValidator.validateClientId(clientId);
        if (clientFailure.isPresent()) {
            throw denyValidation(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    clientFailure.get(), now);
        }
        if (!tokenContext.clientBound()) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_NOT_CLIENT_BOUND", "Sender-constrained token binding (mTLS/DPoP) is required", now);
        }
        if (tokenContext.isExpiredAt(now)) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_EXPIRED", "Access token has expired", now);
        }
        if (trimmedConsentId == null || trimmedScope == null) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and requested scope are required", now);
        }
        Optional<ConsentScopeInputValidator.ValidationFailure> consentIdFailure =
                ConsentScopeInputValidator.validateConsentId(consentId);
        if (consentIdFailure.isPresent()) {
            throw denyValidation(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    consentIdFailure.get(), now);
        }
        Optional<ConsentScopeInputValidator.ValidationFailure> scopeSyntaxFailure =
                ConsentScopeInputValidator.validateRequestedScope(requestedScope);
        if (scopeSyntaxFailure.isPresent()) {
            throw denyValidation(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    scopeSyntaxFailure.get(), now);
        }
        if (tokenContext.boundConsentId() == null || !trimmedConsentId.equals(tokenContext.boundConsentId().trim())) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_CONSENT_MISMATCH", "Access token consent_id claim does not match target consent", now);
        }

        ConsentScope parsedRequested;
        try {
            parsedRequested = ConsentScope.parseRequired(trimmedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", ex.getMessage(), now);
        }

        Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
        if (consent == null) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId, now);
        }

        Consent refreshed = consent.expireIfNeeded(now);
        if (!refreshed.equals(consent)) {
            consentRepository.save(refreshed);
        }
        String grantedScope = refreshed.scope().asOAuthScope();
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
        if (!tokenContext.hasAllScopes(parsedRequested.values())) {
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
        return new EnforcedScopeResult(decision, entry);
    }

    @Override
    public EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        Optional<ConsentScopeInputValidator.ValidationFailure> accountFailure =
                ConsentScopeInputValidator.validateAccountId(accountId);
        if (accountFailure.isPresent()) {
            String clientId = tokenContext == null ? null : tokenContext.clientId();
            throw denyValidation(trimOrNull(consentId), clientId, interactionId, "balances", null,
                    accountFailure.get(), clock.instant());
        }
        String validatedAccountId = accountId.trim();
        EnforcedScopeResult enforced = enforceScope(consentId, "balances", tokenContext, interactionId);
        List<AispBalance> balances = aispDataPort.findBalances(validatedAccountId, 50);
        if (balances.isEmpty()) {
            throw new AispAccountNotFoundException("Account balances not found for account: " + validatedAccountId);
        }
        return new EnforcedBalanceResult(enforced.decision(), balances, enforced.auditEntry());
    }

    @Override
    public List<ConsentScopeAuditEntry> getAuditTrail(String consentId) {
        Optional<ConsentScopeInputValidator.ValidationFailure> failure =
                ConsentScopeInputValidator.validateConsentId(consentId);
        if (failure.isPresent()) {
            ConsentScopeInputValidator.ValidationFailure detail = failure.get();
            throw new ConsentScopeInputValidationException(
                    detail.reasonCode(), detail.message(), "", "", detail.fieldName());
        }
        return auditPort.findByConsentId(consentId.trim());
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    private ConsentScopeInputValidationException denyValidation(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            ConsentScopeInputValidator.ValidationFailure failure,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
                auditId,
                ConsentScopeInputValidator.sanitizeForAudit(consentId),
                ConsentScopeInputValidator.sanitizeForAudit(clientId),
                ConsentScopeInputValidator.sanitizeForAudit(interactionId),
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                failure.reasonCode(),
                ConsentScopeInputValidator.sanitizeForAudit(requestedScope),
                grantedScope,
                now
        );
        return new ConsentScopeInputValidationException(
                failure.reasonCode(), failure.message(), auditId, entry.entryHash(), failure.fieldName());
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

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
