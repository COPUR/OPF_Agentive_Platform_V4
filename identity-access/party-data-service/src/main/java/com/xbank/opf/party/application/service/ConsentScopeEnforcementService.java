package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeIdempotencyPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Single-domain hexagonal application service validating Open Finance consent scopes fail-closed,
 * enforcing client-scoped atomic idempotency (OPF-130), and appending every granted, replayed, or
 * denied transition into a tamper-evident hash-chained audit trail (OPF-134).
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    private static final String OP_ENFORCE_SCOPE = "ENFORCE_SCOPE";
    private static final String OP_ENFORCE_BALANCES = "ENFORCE_BALANCES";

    private final ConsentRepositoryPort consentRepository;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final ConsentScopeIdempotencyPort idempotencyPort;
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
        this.idempotencyPort = null;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            ConsentScopeIdempotencyPort idempotencyPort,
            Clock clock
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.idempotencyPort = Objects.requireNonNull(idempotencyPort, "idempotencyPort is required");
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
        ValidatedContext ctx = validateFailClosed(consentId, requestedScope, tokenContext, interactionId, now);

        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
                auditId,
                ctx.consentId(),
                ctx.clientId(),
                interactionId,
                ConsentScopeEnforcementDecision.Outcome.GRANTED,
                "CONSENT_SCOPE_GRANTED",
                ctx.requestedScope(),
                ctx.grantedScope(),
                now
        );
        ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                ConsentScopeEnforcementDecision.Outcome.GRANTED,
                "CONSENT_SCOPE_GRANTED",
                ctx.consentId(),
                ctx.requestedScope(),
                ctx.grantedScope(),
                ctx.clientId(),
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
        EnforcedScopeResult enforced = enforceScope(consentId, "balances", tokenContext, interactionId);
        List<AispBalance> balances = aispDataPort.findBalances(accountId, 50);
        if (balances.isEmpty()) {
            throw new AispAccountNotFoundException("Account balances not found for account: " + accountId);
        }
        return new EnforcedBalanceResult(enforced.decision(), balances, enforced.auditEntry());
    }

    @Override
    public IdempotentScopeResult enforceScopeIdempotent(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            String idempotencyKey
    ) {
        if (idempotencyPort == null) {
            throw new IllegalStateException("ConsentScopeIdempotencyPort is not configured");
        }
        Instant now = clock.instant();
        ValidatedContext ctx = validateFailClosed(consentId, requestedScope, tokenContext, interactionId, now);
        String clientId = requireClientId(ctx, interactionId, now);
        String normalizedKey = requireValidIdempotencyKey(ctx, clientId, interactionId, idempotencyKey, now);

        String fingerprint = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                OP_ENFORCE_SCOPE,
                ctx.consentId(),
                ctx.canonicalRequestedScope(),
                "",
                clientId
        );

        AtomicReference<ConsentScopeAuditEntry> recordedAudit = new AtomicReference<>();
        ConsentScopeIdempotencyPort.ResolutionResult resolution = idempotencyPort.resolveOrComputeAtomically(
                clientId,
                normalizedKey,
                fingerprint,
                () -> {
                    String auditId = "aud-scope-" + UUID.randomUUID();
                    String decisionId = "dec-scope-" + UUID.randomUUID();
                    ConsentScopeAuditEntry entry = auditPort.append(
                            auditId,
                            ctx.consentId(),
                            clientId,
                            interactionId,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_GRANTED",
                            ctx.canonicalRequestedScope(),
                            ctx.grantedScope(),
                            now
                    );
                    recordedAudit.set(entry);
                    ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_GRANTED",
                            ctx.consentId(),
                            ctx.canonicalRequestedScope(),
                            ctx.grantedScope(),
                            clientId,
                            interactionId,
                            now
                    );
                    return new ConsentScopeIdempotencyRecord(
                            decisionId,
                            clientId,
                            normalizedKey,
                            OP_ENFORCE_SCOPE,
                            ctx.consentId(),
                            ctx.canonicalRequestedScope(),
                            "",
                            fingerprint,
                            decision,
                            auditId,
                            entry.entryHash(),
                            List.of(),
                            now
                    );
                }
        );

        ConsentScopeIdempotencyRecord rec = resolution.record();
        return switch (resolution.status()) {
            case RECORDED -> new IdempotentScopeResult(
                    rec.decisionId(),
                    normalizedKey,
                    fingerprint,
                    false,
                    rec.originalAuditId(),
                    rec.originalDecision(),
                    recordedAudit.get()
            );
            case IDEMPOTENT_REPLAY_MATCH -> {
                String replayAuditId = "aud-scope-" + UUID.randomUUID();
                ConsentScopeAuditEntry replayEntry = auditPort.append(
                        replayAuditId,
                        ctx.consentId(),
                        clientId,
                        interactionId,
                        ConsentScopeEnforcementDecision.Outcome.IDEMPOTENT_REPLAY,
                        "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                        ctx.canonicalRequestedScope(),
                        ctx.grantedScope(),
                        now
                );
                yield new IdempotentScopeResult(
                        rec.decisionId(),
                        normalizedKey,
                        fingerprint,
                        true,
                        rec.originalAuditId(),
                        rec.originalDecision(),
                        replayEntry
                );
            }
            case IDEMPOTENCY_PAYLOAD_CONFLICT -> throw deny(
                    ctx.consentId(),
                    clientId,
                    interactionId,
                    ctx.canonicalRequestedScope(),
                    ctx.grantedScope(),
                    "IDEMPOTENCY_PAYLOAD_CONFLICT",
                    "Idempotency-Key was already used with a different consent scope enforcement payload",
                    true,
                    now
            );
        };
    }

    @Override
    public IdempotentBalanceResult enforceAndReadBalancesIdempotent(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            String idempotencyKey
    ) {
        if (idempotencyPort == null) {
            throw new IllegalStateException("ConsentScopeIdempotencyPort is not configured");
        }
        Instant now = clock.instant();
        ValidatedContext ctx = validateFailClosed(consentId, "balances", tokenContext, interactionId, now);
        String clientId = requireClientId(ctx, interactionId, now);
        String trimmedAccountId = trimOrNull(accountId);
        if (trimmedAccountId == null) {
            throw deny(
                    ctx.consentId(),
                    clientId,
                    interactionId,
                    ctx.canonicalRequestedScope(),
                    ctx.grantedScope(),
                    "INVALID_ACCOUNT_REQUEST",
                    "Account ID is required for idempotent balance enforcement",
                    false,
                    now
            );
        }
        String normalizedKey = requireValidIdempotencyKey(ctx, clientId, interactionId, idempotencyKey, now);

        String fingerprint = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                OP_ENFORCE_BALANCES,
                ctx.consentId(),
                ctx.canonicalRequestedScope(),
                trimmedAccountId,
                clientId
        );

        AtomicReference<ConsentScopeAuditEntry> recordedAudit = new AtomicReference<>();
        ConsentScopeIdempotencyPort.ResolutionResult resolution = idempotencyPort.resolveOrComputeAtomically(
                clientId,
                normalizedKey,
                fingerprint,
                () -> {
                    List<AispBalance> balances = aispDataPort.findBalances(trimmedAccountId, 50);
                    if (balances.isEmpty()) {
                        throw new AispAccountNotFoundException("Account balances not found for account: " + trimmedAccountId);
                    }
                    String auditId = "aud-scope-" + UUID.randomUUID();
                    String decisionId = "dec-scope-" + UUID.randomUUID();
                    ConsentScopeAuditEntry entry = auditPort.append(
                            auditId,
                            ctx.consentId(),
                            clientId,
                            interactionId,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_GRANTED",
                            ctx.canonicalRequestedScope(),
                            ctx.grantedScope(),
                            now
                    );
                    recordedAudit.set(entry);
                    ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_GRANTED",
                            ctx.consentId(),
                            ctx.canonicalRequestedScope(),
                            ctx.grantedScope(),
                            clientId,
                            interactionId,
                            now
                    );
                    return new ConsentScopeIdempotencyRecord(
                            decisionId,
                            clientId,
                            normalizedKey,
                            OP_ENFORCE_BALANCES,
                            ctx.consentId(),
                            ctx.canonicalRequestedScope(),
                            trimmedAccountId,
                            fingerprint,
                            decision,
                            auditId,
                            entry.entryHash(),
                            balances,
                            now
                    );
                }
        );

        ConsentScopeIdempotencyRecord rec = resolution.record();
        return switch (resolution.status()) {
            case RECORDED -> new IdempotentBalanceResult(
                    rec.decisionId(),
                    normalizedKey,
                    fingerprint,
                    false,
                    rec.originalAuditId(),
                    rec.originalDecision(),
                    rec.balanceSnapshot(),
                    recordedAudit.get()
            );
            case IDEMPOTENT_REPLAY_MATCH -> {
                String replayAuditId = "aud-scope-" + UUID.randomUUID();
                ConsentScopeAuditEntry replayEntry = auditPort.append(
                        replayAuditId,
                        ctx.consentId(),
                        clientId,
                        interactionId,
                        ConsentScopeEnforcementDecision.Outcome.IDEMPOTENT_REPLAY,
                        "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                        ctx.canonicalRequestedScope(),
                        ctx.grantedScope(),
                        now
                );
                yield new IdempotentBalanceResult(
                        rec.decisionId(),
                        normalizedKey,
                        fingerprint,
                        true,
                        rec.originalAuditId(),
                        rec.originalDecision(),
                        rec.balanceSnapshot(),
                        replayEntry
                );
            }
            case IDEMPOTENCY_PAYLOAD_CONFLICT -> throw deny(
                    ctx.consentId(),
                    clientId,
                    interactionId,
                    ctx.canonicalRequestedScope(),
                    ctx.grantedScope(),
                    "IDEMPOTENCY_PAYLOAD_CONFLICT",
                    "Idempotency-Key was already used with a different consent balance enforcement payload",
                    true,
                    now
            );
        };
    }

    @Override
    public List<ConsentScopeAuditEntry> getAuditTrail(String consentId) {
        return auditPort.findByConsentId(consentId);
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    private ValidatedContext validateFailClosed(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Instant now
    ) {
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedScope = trimOrNull(requestedScope);

        if (tokenContext == null || !tokenContext.authenticated()) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_UNAUTHENTICATED", "Authenticated OAuth2 token is required", false, now);
        }
        if (!tokenContext.clientBound()) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_NOT_CLIENT_BOUND", "Sender-constrained token binding (mTLS/DPoP) is required", false, now);
        }
        if (tokenContext.isExpiredAt(now)) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_EXPIRED", "Access token has expired", false, now);
        }
        if (trimmedConsentId == null || trimmedScope == null) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and requested scope are required", false, now);
        }
        if (tokenContext.boundConsentId() == null || !trimmedConsentId.equals(tokenContext.boundConsentId().trim())) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "TOKEN_CONSENT_MISMATCH", "Access token consent_id claim does not match target consent", false, now);
        }

        ConsentScope parsedRequested;
        try {
            parsedRequested = ConsentScope.parseRequired(trimmedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", ex.getMessage(), false, now);
        }

        Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
        if (consent == null) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId, false, now);
        }

        Consent refreshed = consent.expireIfNeeded(now);
        if (!refreshed.equals(consent)) {
            consentRepository.save(refreshed);
        }
        String grantedScope = refreshed.scope().asOAuthScope();
        if (refreshed.status() == ConsentStatus.EXPIRED) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_EXPIRED", "Consent has expired; re-authentication is required", false, now);
        }
        if (refreshed.status() == ConsentStatus.REVOKED) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_REVOKED", "Consent has been revoked", false, now);
        }
        if (refreshed.status() != ConsentStatus.AUTHORISED) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_NOT_AUTHORISED", "Consent is not authorised", false, now);
        }
        if (!refreshed.scope().includes(parsedRequested)) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_SCOPE_INSUFFICIENT", "Requested scope exceeds authorised consent scope", false, now);
        }
        if (!tokenContext.hasScope(trimmedScope)) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "TOKEN_SCOPE_INSUFFICIENT", "Access token does not include requested scope", false, now);
        }

        return new ValidatedContext(
                trimmedConsentId,
                trimmedScope,
                parsedRequested.asOAuthScope(),
                grantedScope,
                clientId
        );
    }

    private String requireClientId(ValidatedContext ctx, String interactionId, Instant now) {
        String trimmedClientId = trimOrNull(ctx.clientId());
        if (trimmedClientId == null) {
            throw deny(
                    ctx.consentId(),
                    null,
                    interactionId,
                    ctx.canonicalRequestedScope(),
                    ctx.grantedScope(),
                    "TOKEN_CLIENT_ID_MISSING",
                    "Authenticated token must carry client_id for idempotent scope enforcement",
                    false,
                    now
            );
        }
        return trimmedClientId;
    }

    private String requireValidIdempotencyKey(
            ValidatedContext ctx,
            String clientId,
            String interactionId,
            String idempotencyKey,
            Instant now
    ) {
        if (!ConsentScopeIdempotencyRecord.isValidIdempotencyKey(idempotencyKey)) {
            throw deny(
                    ctx.consentId(),
                    clientId,
                    interactionId,
                    ctx.canonicalRequestedScope(),
                    ctx.grantedScope(),
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be non-blank, <= 128 characters, and free of control characters",
                    false,
                    now
            );
        }
        return idempotencyKey.trim();
    }

    private ConsentScopeEnforcementException deny(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            boolean conflict,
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
        return new ConsentScopeEnforcementException(reasonCode, message, auditId, entry.entryHash(), conflict);
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private record ValidatedContext(
            String consentId,
            String requestedScope,
            String canonicalRequestedScope,
            String grantedScope,
            String clientId
    ) {
    }
}
