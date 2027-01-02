package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentAuditQueryDisabledException;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentIdempotencyDisabledException;
import com.xbank.opf.party.domain.model.ConsentIdempotencyRecordNotFoundException;
import com.xbank.opf.party.domain.model.ConsentObservabilityDisabledException;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fail-closed Open Finance consent scope enforcement, optimistic CAS concurrency control,
 * atomic revocation, tamper-evident audit trail, operational observability diagnostics,
 * and client-scoped idempotency controller (OPF-134, OPF-139, OPF-147, OPF-149).
 */
@RestController
@RequestMapping("/open-banking/v3.1/aisp/consents")
public class ConsentScopeEnforcementController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";
    private static final String AUDIT_VERIFIED_HEADER = "X-Audit-Chain-Verified";
    private static final String TRACEPARENT_HEADER = "traceparent";
    private static final String FAILURE_CATEGORY_HEADER = "X-Consent-Failure-Category";
    private static final String RETRYABLE_HEADER = "X-Consent-Retryable";
    private static final String OBSERVABILITY_HEALTH_HEADER = "X-Observability-Health";
    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENT_REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String IDEMPOTENCY_KEY_RESPONSE_HEADER = "X-Idempotency-Key";

    private final EnforceConsentScopeUseCase enforceConsentScopeUseCase;

    public ConsentScopeEnforcementController(EnforceConsentScopeUseCase enforceConsentScopeUseCase) {
        this.enforceConsentScopeUseCase = enforceConsentScopeUseCase;
    }

    @GetMapping("/{consentId}/accounts/{accountId}/balances")
    public ResponseEntity<Map<String, Object>> getEnforcedBalances(
            @PathVariable String consentId,
            @PathVariable String accountId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        Long expectedVersion = parseIfMatchVersion(ifMatch, resolvedTraceparent);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        EnforceConsentScopeUseCase.EnforcedBalanceResult result = enforceConsentScopeUseCase.enforceAndReadBalances(
                consentId,
                accountId,
                tokenContext,
                resolvedInteraction,
                expectedVersion,
                resolvedTraceparent,
                idempotencyKey
        );
        List<Map<String, Object>> balances = result.balances().stream()
                .map(ConsentScopeEnforcementController::toBalanceDto)
                .toList();
        ConsentScopeAuditEntry audit = result.auditEntry();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("TotalPages", 1);
        meta.put("ConsentVersion", result.consentVersion());
        meta.put("AuditId", audit.auditId());
        meta.put("AuditSequence", audit.sequence());
        meta.put("AuditHash", audit.entryHash());
        meta.put("TraceId", ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent));
        meta.put("IdempotentReplay", result.idempotentReplay());
        meta.put("OriginalAuditId", result.originalAuditId());
        if (result.idempotencyKey() != null && !result.idempotencyKey().isBlank()) {
            meta.put("IdempotencyKey", result.idempotencyKey());
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, audit.entryHash())
                .header(HttpHeaders.ETAG, formatEtag(result.consentVersion()))
                .header(IDEMPOTENT_REPLAY_HEADER, Boolean.toString(result.idempotentReplay()));
        if (result.idempotencyKey() != null && !result.idempotencyKey().isBlank()) {
            builder.header(IDEMPOTENCY_KEY_RESPONSE_HEADER, result.idempotencyKey());
        }
        return builder.body(Map.of(
                "Data", Map.of("Balance", balances),
                "Links", Map.of("Self", "/open-banking/v3.1/aisp/consents/" + consentId + "/accounts/" + accountId + "/balances"),
                "Meta", meta
        ));
    }

    public ResponseEntity<EnforcementResponse> enforceScope(
            String consentId,
            String interactionId,
            String ifMatch,
            ScopeEnforcementRequest request,
            Authentication authentication
    ) {
        return enforceScope(consentId, interactionId, ifMatch, null, null, request, authentication);
    }

    @PostMapping("/{consentId}/enforce")
    public ResponseEntity<EnforcementResponse> enforceScope(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @RequestBody(required = false) ScopeEnforcementRequest request,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        Long headerVersion = parseIfMatchVersion(ifMatch, resolvedTraceparent);
        Long expectedVersion = headerVersion != null
                ? headerVersion
                : (request == null ? null : request.expectedVersion());
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        String requestedScope = request == null ? null : request.requestedScope();
        EnforceConsentScopeUseCase.EnforcedScopeResult result = enforceConsentScopeUseCase.enforceScope(
                consentId,
                requestedScope,
                tokenContext,
                resolvedInteraction,
                expectedVersion,
                resolvedTraceparent,
                idempotencyKey
        );
        ConsentScopeAuditEntry audit = result.auditEntry();
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, audit.entryHash())
                .header(HttpHeaders.ETAG, formatEtag(result.consentVersion()))
                .header(IDEMPOTENT_REPLAY_HEADER, Boolean.toString(result.idempotentReplay()));
        if (result.idempotencyKey() != null && !result.idempotencyKey().isBlank()) {
            builder.header(IDEMPOTENCY_KEY_RESPONSE_HEADER, result.idempotencyKey());
        }
        return builder.body(new EnforcementResponse(
                result.decision().outcome().name(),
                result.decision().reasonCode(),
                result.decision().consentId(),
                result.decision().requestedScope(),
                result.decision().grantedScope(),
                result.consentVersion(),
                audit.auditId(),
                audit.sequence(),
                audit.entryHash(),
                result.idempotentReplay(),
                result.idempotencyKey(),
                result.originalAuditId()
        ));
    }

    public ResponseEntity<RevocationResponse> revokeConsent(
            String consentId,
            String interactionId,
            String ifMatch,
            Authentication authentication
    ) {
        return revokeConsent(consentId, interactionId, ifMatch, null, null, authentication);
    }

    @PostMapping("/{consentId}/revoke")
    public ResponseEntity<RevocationResponse> revokeConsent(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        Long expectedVersion = parseIfMatchVersion(ifMatch, resolvedTraceparent);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        EnforceConsentScopeUseCase.RevocationResult result = enforceConsentScopeUseCase.revokeConsent(
                consentId,
                expectedVersion,
                tokenContext,
                resolvedInteraction,
                resolvedTraceparent,
                idempotencyKey
        );
        ConsentScopeAuditEntry audit = result.auditEntry();
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, audit.entryHash())
                .header(HttpHeaders.ETAG, formatEtag(result.consentVersion()))
                .header(IDEMPOTENT_REPLAY_HEADER, Boolean.toString(result.idempotentReplay()));
        if (result.idempotencyKey() != null && !result.idempotencyKey().isBlank()) {
            builder.header(IDEMPOTENCY_KEY_RESPONSE_HEADER, result.idempotencyKey());
        }
        return builder.body(new RevocationResponse(
                result.consentId(),
                result.status().name(),
                result.consentVersion(),
                audit.auditId(),
                audit.sequence(),
                audit.entryHash(),
                result.idempotentReplay(),
                result.idempotencyKey(),
                result.originalAuditId()
        ));
    }

    @GetMapping("/{consentId}/idempotency/{idempotencyKey}")
    public ResponseEntity<IdempotencyRecordResponse> getIdempotencyRecord(
            @PathVariable String consentId,
            @PathVariable String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        ConsentScopeIdempotencyRecord record = enforceConsentScopeUseCase
                .getIdempotencyRecord(consentId, idempotencyKey, tokenContext)
                .orElseThrow(() -> new ConsentIdempotencyRecordNotFoundException(
                        "No active idempotency record found for consent " + consentId));
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(IDEMPOTENCY_KEY_RESPONSE_HEADER, record.idempotencyKey())
                .body(IdempotencyRecordResponse.from(record));
    }

    @GetMapping("/{consentId}/audit-trail")
    public ResponseEntity<AuditTrailResponse> getAuditTrail(
            @PathVariable String consentId,
            @RequestParam(name = "limit", required = false) Integer limit,
            @RequestParam(name = "outcome", required = false) String outcome,
            @RequestParam(name = "interactionId", required = false) String filterInteractionId,
            @RequestParam(name = "afterSequence", required = false) Long afterSequence,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        int defaultLimit = enforceConsentScopeUseCase.maxAuditQueryItems();
        if (limit == null && outcome == null && filterInteractionId == null && afterSequence == null) {
            ConsentScopeAuditPage page = enforceConsentScopeUseCase.queryAuditTrail(
                    new ConsentScopeAuditQuery(consentId, null, null, null, defaultLimit),
                    resolvedTraceparent
            );
            return ResponseEntity.ok()
                    .header(INTERACTION_HEADER, resolvedInteraction)
                    .header(TRACEPARENT_HEADER, resolvedTraceparent)
                    .header(AUDIT_HASH_HEADER, page.headHash())
                    .header(AUDIT_VERIFIED_HEADER, Boolean.toString(page.chainVerified()))
                    .body(new AuditTrailResponse(
                            consentId,
                            page.chainVerified(),
                            page.entries().size(),
                            page.entries(),
                            page.totalMatching(),
                            page.truncated(),
                            page.anchorSequence(),
                            page.headSequence(),
                            page.headHash()
                    ));
        }
        ConsentScopeEnforcementDecision.Outcome parsedOutcome = parseOutcomeFilter(outcome);
        int effectiveLimit = limit == null ? defaultLimit : limit;
        ConsentScopeAuditPage page = enforceConsentScopeUseCase.queryAuditTrail(
                new ConsentScopeAuditQuery(consentId, parsedOutcome, filterInteractionId, afterSequence, effectiveLimit),
                resolvedTraceparent
        );
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, page.headHash())
                .header(AUDIT_VERIFIED_HEADER, Boolean.toString(page.chainVerified()))
                .body(new AuditTrailResponse(
                        consentId,
                        page.chainVerified(),
                        page.entries().size(),
                        page.entries(),
                        page.totalMatching(),
                        page.truncated(),
                        page.anchorSequence(),
                        page.headSequence(),
                        page.headHash()
                ));
    }

    @GetMapping("/{consentId}/audit-trail/verify")
    public ResponseEntity<ConsentScopeAuditVerificationReport> verifyAuditTrail(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        ConsentScopeAuditVerificationReport report =
                enforceConsentScopeUseCase.verifyAuditTrail(consentId, resolvedTraceparent);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, report.headHash())
                .header(AUDIT_VERIFIED_HEADER, Boolean.toString(report.chainVerified()))
                .body(report);
    }

    @GetMapping("/diagnostics")
    public ResponseEntity<ConsentObservabilitySnapshot> getObservabilityDiagnostics(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        ConsentObservabilitySnapshot snapshot = enforceConsentScopeUseCase.getObservabilityDiagnostics();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(OBSERVABILITY_HEALTH_HEADER, snapshot.healthStatus())
                .body(snapshot);
    }

    @GetMapping("/{consentId}/diagnostics/failures")
    public ResponseEntity<ConsentFailureDiagnosticsResponse> getConsentFailureDiagnostics(
            @PathVariable String consentId,
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        List<ConsentScopeTelemetryEvent> failures = enforceConsentScopeUseCase.getRecentFailures(consentId, limit);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .body(new ConsentFailureDiagnosticsResponse(consentId, limit, failures.size(), failures));
    }

    @ExceptionHandler(ConsentScopeIdempotencyConflictException.class)
    public ResponseEntity<IdempotencyConflictErrorResponse> handleIdempotencyConflict(
            ConsentScopeIdempotencyConflictException ex
    ) {
        String resolvedTraceparent = resolveExceptionTraceparent(ex.traceparent());
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.CONFLICT)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, ex.failureCategory().name())
                .header(RETRYABLE_HEADER, Boolean.toString(ex.retryable()));
        if (!ex.idempotencyKey().isBlank()) {
            builder.header(IDEMPOTENCY_KEY_RESPONSE_HEADER, ex.idempotencyKey());
        }
        if (ex.entryHash() != null && !ex.entryHash().isBlank()) {
            builder.header(AUDIT_HASH_HEADER, ex.entryHash());
        }
        return builder.body(new IdempotencyConflictErrorResponse(
                ex.reasonCode(),
                ex.getMessage(),
                ex.idempotencyKey(),
                ex.expectedFingerprint(),
                ex.actualFingerprint(),
                ex.auditId(),
                ex.entryHash(),
                ex.failureCategory().name(),
                ex.retryable(),
                traceId,
                resolvedTraceparent
        ));
    }

    @ExceptionHandler(ConsentScopeConcurrencyConflictException.class)
    public ResponseEntity<ConcurrencyConflictErrorResponse> handleConcurrencyConflict(
            ConsentScopeConcurrencyConflictException ex
    ) {
        String resolvedTraceparent = resolveExceptionTraceparent(ex.traceparent());
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.CONFLICT)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, ex.failureCategory().name())
                .header(RETRYABLE_HEADER, Boolean.toString(ex.retryable()));
        if (ex.entryHash() != null && !ex.entryHash().isBlank()) {
            builder.header(AUDIT_HASH_HEADER, ex.entryHash());
        }
        return builder.body(new ConcurrencyConflictErrorResponse(
                ex.reasonCode(),
                ex.getMessage(),
                ex.auditId(),
                ex.entryHash(),
                ex.expectedVersion(),
                ex.actualVersion(),
                ex.failureCategory().name(),
                ex.retryable(),
                traceId,
                resolvedTraceparent
        ));
    }

    @ExceptionHandler(ConsentScopeEnforcementException.class)
    public ResponseEntity<EnforcementErrorResponse> handleEnforcementDenied(ConsentScopeEnforcementException ex) {
        String resolvedTraceparent = resolveExceptionTraceparent(ex.traceparent());
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.FORBIDDEN)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, ex.failureCategory().name())
                .header(RETRYABLE_HEADER, Boolean.toString(ex.retryable()));
        if (ex.entryHash() != null && !ex.entryHash().isBlank()) {
            builder.header(AUDIT_HASH_HEADER, ex.entryHash());
        }
        return builder.body(new EnforcementErrorResponse(
                ex.reasonCode(),
                ex.getMessage(),
                ex.auditId(),
                ex.entryHash(),
                ex.failureCategory().name(),
                ex.retryable(),
                traceId,
                resolvedTraceparent
        ));
    }

    @ExceptionHandler(AispAccountNotFoundException.class)
    public ResponseEntity<EnforcementErrorResponse> handleAccountNotFound(AispAccountNotFoundException ex) {
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.RESOURCE_NOT_FOUND;
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        "ACCOUNT_NOT_FOUND",
                        ex.getMessage(),
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(ConsentIdempotencyRecordNotFoundException.class)
    public ResponseEntity<EnforcementErrorResponse> handleIdempotencyRecordNotFound(
            ConsentIdempotencyRecordNotFoundException ex
    ) {
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.RESOURCE_NOT_FOUND;
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        ex.reasonCode(),
                        ex.getMessage(),
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<EnforcementErrorResponse> handleInvalidDiagnosticArgument(IllegalArgumentException ex) {
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.VALIDATION_FAILURE;
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        "INVALID_DIAGNOSTIC_LIMIT",
                        ex.getMessage(),
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(ConsentObservabilityDisabledException.class)
    public ResponseEntity<EnforcementErrorResponse> handleObservabilityDisabled(
            ConsentObservabilityDisabledException ex
    ) {
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.SYSTEM_FAILURE;
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        ex.reasonCode(),
                        ex.getMessage(),
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(ConsentIdempotencyDisabledException.class)
    public ResponseEntity<EnforcementErrorResponse> handleIdempotencyDisabled(
            ConsentIdempotencyDisabledException ex
    ) {
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.SYSTEM_FAILURE;
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        ex.reasonCode(),
                        ex.getMessage(),
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(ConsentAuditQueryDisabledException.class)
    public ResponseEntity<EnforcementErrorResponse> handleAuditQueryDisabled(
            ConsentAuditQueryDisabledException ex
    ) {
        String resolvedTraceparent = resolveExceptionTraceparent(ex.traceparent());
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.SYSTEM_FAILURE;
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        ex.reasonCode(),
                        ex.getMessage(),
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    private static ConsentScopeEnforcementDecision.Outcome parseOutcomeFilter(String outcome) {
        if (outcome == null || outcome.isBlank()) {
            return null;
        }
        try {
            return ConsentScopeEnforcementDecision.Outcome.valueOf(outcome.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("outcome filter must be GRANTED or DENIED");
        }
    }

    private static String resolveExceptionTraceparent(String traceparent) {
        return ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
    }

    private static Long parseIfMatchVersion(String ifMatch, String traceparent) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return null;
        }
        String candidate = ifMatch.trim();
        if (candidate.startsWith("W/") || candidate.startsWith("w/")) {
            candidate = candidate.substring(2).trim();
        }
        if (candidate.startsWith("\"") && candidate.endsWith("\"") && candidate.length() >= 2) {
            candidate = candidate.substring(1, candidate.length() - 1).trim();
        }
        try {
            long version = Long.parseLong(candidate);
            if (version < 0L) {
                throw new ConsentScopeEnforcementException(
                        "INVALID_VERSION_HEADER", "If-Match version must be non-negative", "", "", traceparent);
            }
            return version;
        } catch (NumberFormatException ex) {
            throw new ConsentScopeEnforcementException(
                    "INVALID_VERSION_HEADER", "Malformed If-Match consent version header", "", "", traceparent);
        }
    }

    private static String formatEtag(long version) {
        return "\"" + version + "\"";
    }

    private static ConsentTokenContext extractTokenContext(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth) || !authentication.isAuthenticated()) {
            return ConsentTokenContext.unauthenticated();
        }
        Jwt jwt = jwtAuth.getToken();
        String clientId = firstNonBlank(jwt.getClaimAsString("client_id"), jwt.getClaimAsString("azp"), jwt.getSubject());
        Set<String> scopes = extractScopes(jwt, jwtAuth.getAuthorities());
        String boundConsentId = jwt.getClaimAsString("consent_id");
        boolean clientBound = isClientBound(jwt);
        return ConsentTokenContext.authenticated(clientId, scopes, boundConsentId, jwt.getExpiresAt(), clientBound);
    }

    private static Set<String> extractScopes(Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
        Set<String> scopes = new LinkedHashSet<>();
        Object scopeClaim = jwt.getClaim("scope");
        if (scopeClaim instanceof String scopeText && !scopeText.isBlank()) {
            for (String token : scopeText.trim().split("[,\\s]+")) {
                if (!token.isBlank()) {
                    scopes.add(token.trim());
                }
            }
        } else if (scopeClaim instanceof Collection<?> values) {
            for (Object v : values) {
                if (v != null && !v.toString().isBlank()) {
                    scopes.add(v.toString().trim());
                }
            }
        }
        for (GrantedAuthority authority : authorities) {
            String name = authority.getAuthority();
            if (name != null && name.startsWith("SCOPE_")) {
                scopes.add(name.substring("SCOPE_".length()));
            }
        }
        return scopes;
    }

    private static boolean isClientBound(Jwt jwt) {
        Object cnf = jwt.getClaim("cnf");
        if (cnf instanceof Map<?, ?> cnfMap) {
            Object x5t = cnfMap.get("x5t#S256");
            Object jkt = cnfMap.get("jkt");
            if ((x5t != null && !x5t.toString().isBlank()) || (jkt != null && !jkt.toString().isBlank())) {
                return true;
            }
        }
        String binding = jwt.getClaimAsString("opf_client_binding");
        return "MTLS".equalsIgnoreCase(binding)
                || "DPOP".equalsIgnoreCase(binding)
                || "PRIVATE_KEY_JWT".equalsIgnoreCase(binding);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private static Map<String, Object> toBalanceDto(AispBalance balance) {
        return Map.of(
                "AccountId", balance.accountId(),
                "Type", balance.balanceType(),
                "CreditDebitIndicator", balance.creditDebitIndicator(),
                "DateTime", balance.dateTime().toString(),
                "Amount", Map.of(
                        "Amount", balance.amount(),
                        "Currency", balance.currency()
                )
        );
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record ScopeEnforcementRequest(String requestedScope, Long expectedVersion) {
    }

    public record EnforcementResponse(
            String outcome,
            String reasonCode,
            String consentId,
            String requestedScope,
            String grantedScope,
            long consentVersion,
            String auditId,
            long auditSequence,
            String auditHash,
            boolean idempotentReplay,
            String idempotencyKey,
            String originalAuditId
    ) {
    }

    public record RevocationResponse(
            String consentId,
            String status,
            long consentVersion,
            String auditId,
            long auditSequence,
            String auditHash,
            boolean idempotentReplay,
            String idempotencyKey,
            String originalAuditId
    ) {
    }

    public record IdempotencyRecordResponse(
            String idempotencyKey,
            String operation,
            String consentId,
            String requestedScope,
            String accountId,
            Long expectedVersion,
            String payloadFingerprint,
            String outcome,
            String reasonCode,
            long consentVersion,
            String originalAuditId,
            String originalAuditHash,
            long replayCount,
            Instant createdAt,
            Instant expiresAt,
            Instant lastReplayedAt
    ) {
        static IdempotencyRecordResponse from(ConsentScopeIdempotencyRecord record) {
            return new IdempotencyRecordResponse(
                    record.idempotencyKey(),
                    record.operation(),
                    record.consentId(),
                    record.requestedScope(),
                    record.accountId(),
                    record.expectedVersion(),
                    record.payloadFingerprint(),
                    record.outcome().name(),
                    record.reasonCode(),
                    record.consentVersion(),
                    record.originalAuditId(),
                    record.originalAuditHash(),
                    record.replayCount(),
                    record.createdAt(),
                    record.expiresAt(),
                    record.lastReplayedAt()
            );
        }
    }

    public record AuditTrailResponse(
            String consentId,
            boolean chainVerified,
            int count,
            List<ConsentScopeAuditEntry> entries,
            int totalMatching,
            boolean truncated,
            long anchorSequence,
            long headSequence,
            String headHash
    ) {
        public AuditTrailResponse(
                String consentId,
                boolean chainVerified,
                int count,
                List<ConsentScopeAuditEntry> entries
        ) {
            this(consentId, chainVerified, count, entries, count, false, 0L, 0L, ConsentScopeAuditEntry.GENESIS_HASH);
        }
    }

    public record ConsentFailureDiagnosticsResponse(
            String consentId,
            int limit,
            int count,
            List<ConsentScopeTelemetryEvent> failures
    ) {
    }

    public record EnforcementErrorResponse(
            String code,
            String message,
            String auditId,
            String auditHash,
            String failureCategory,
            boolean retryable,
            String traceId,
            String traceparent
    ) {
    }

    public record ConcurrencyConflictErrorResponse(
            String code,
            String message,
            String auditId,
            String auditHash,
            long expectedVersion,
            long actualVersion,
            String failureCategory,
            boolean retryable,
            String traceId,
            String traceparent
    ) {
    }

    public record IdempotencyConflictErrorResponse(
            String code,
            String message,
            String idempotencyKey,
            String expectedFingerprint,
            String actualFingerprint,
            String auditId,
            String auditHash,
            String failureCategory,
            boolean retryable,
            String traceId,
            String traceparent
    ) {
    }
}
