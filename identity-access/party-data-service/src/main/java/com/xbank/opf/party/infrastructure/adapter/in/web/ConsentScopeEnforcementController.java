package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentIdempotencyDisabledException;
import com.xbank.opf.party.domain.model.ConsentIdempotencyRecordNotFoundException;
import com.xbank.opf.party.domain.model.ConsentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.ConsentInputValidationReport;
import com.xbank.opf.party.domain.model.ConsentInputValidator;
import com.xbank.opf.party.domain.model.ConsentObservabilityDisabledException;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Fail-closed Open Finance consent scope enforcement, optimistic CAS concurrency control,
 * atomic revocation, tamper-evident audit trail, operational observability diagnostics,
 * client-scoped idempotency, and bounded input validation controller
 * (OPF-134, OPF-139, OPF-147, OPF-149, OPF-154).
 */
@RestController
@RequestMapping("/open-banking/v3.1/aisp/consents")
public class ConsentScopeEnforcementController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";
    private static final String TRACEPARENT_HEADER = "traceparent";
    private static final String FAILURE_CATEGORY_HEADER = "X-Consent-Failure-Category";
    private static final String RETRYABLE_HEADER = "X-Consent-Retryable";
    private static final String OBSERVABILITY_HEALTH_HEADER = "X-Observability-Health";
    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENT_REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String IDEMPOTENCY_KEY_RESPONSE_HEADER = "X-Idempotency-Key";
    private static final String INPUT_VALIDATION_STATUS_HEADER = "X-Input-Validation-Status";
    private static final int MAX_IF_MATCH_LENGTH = 64;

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
        String traceparentForService = resolveTraceparentForService(traceparent, resolvedTraceparent);
        Long expectedVersion = parseIfMatchVersion(ifMatch, resolvedTraceparent);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        EnforceConsentScopeUseCase.EnforcedBalanceResult result = enforceConsentScopeUseCase.enforceAndReadBalances(
                consentId,
                accountId,
                tokenContext,
                resolvedInteraction,
                expectedVersion,
                traceparentForService,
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
        String traceparentForService = resolveTraceparentForService(traceparent, resolvedTraceparent);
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
                traceparentForService,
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
        String traceparentForService = resolveTraceparentForService(traceparent, resolvedTraceparent);
        Long expectedVersion = parseIfMatchVersion(ifMatch, resolvedTraceparent);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        EnforceConsentScopeUseCase.RevocationResult result = enforceConsentScopeUseCase.revokeConsent(
                consentId,
                expectedVersion,
                tokenContext,
                resolvedInteraction,
                traceparentForService,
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

    @PostMapping("/{consentId}/validate-input")
    public ResponseEntity<ConsentInputValidationReport> validateInput(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @RequestBody(required = false) InputValidationRequest request,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        String traceparentForService = resolveTraceparentForService(traceparent, resolvedTraceparent);
        Long headerVersion = parseIfMatchVersion(ifMatch, resolvedTraceparent);
        Long expectedVersion = headerVersion != null
                ? headerVersion
                : (request == null ? null : request.expectedVersion());
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        ConsentInputValidationReport report = enforceConsentScopeUseCase.validateEnforcementInput(
                request == null ? null : request.operation(),
                consentId,
                request == null ? null : request.requestedScope(),
                request == null ? null : request.accountId(),
                expectedVersion,
                tokenContext,
                resolvedInteraction,
                traceparentForService,
                idempotencyKey
        );
        ResponseEntity.BodyBuilder builder = (report.valid() ? ResponseEntity.ok() : ResponseEntity.badRequest())
                .header(TRACEPARENT_HEADER, report.traceparent())
                .header(INPUT_VALIDATION_STATUS_HEADER, report.valid() ? "VALID" : "INVALID");
        if (ConsentInputValidator.isSafeIdentifier(resolvedInteraction)) {
            builder.header(INTERACTION_HEADER, resolvedInteraction);
        }
        if (report.auditHash() != null && !report.auditHash().isBlank()) {
            builder.header(AUDIT_HASH_HEADER, report.auditHash());
        }
        if (!report.valid()) {
            ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.VALIDATION_FAILURE;
            builder.header(FAILURE_CATEGORY_HEADER, category.name())
                    .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()));
        }
        return builder.body(report);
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
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        List<ConsentScopeAuditEntry> entries = enforceConsentScopeUseCase.getAuditTrail(consentId);
        boolean chainVerified = enforceConsentScopeUseCase.verifyAuditIntegrity();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .body(new AuditTrailResponse(consentId, chainVerified, entries.size(), entries));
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
    public ResponseEntity<EnforcementErrorResponse> handleAccountNotFound(
            AispAccountNotFoundException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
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
            ConsentIdempotencyRecordNotFoundException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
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
    public ResponseEntity<EnforcementErrorResponse> handleInvalidDiagnosticArgument(
            IllegalArgumentException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.VALIDATION_FAILURE;
        String msg = ex.getMessage() == null ? "Invalid argument" : ex.getMessage();
        String code = msg.toLowerCase(Locale.ROOT).contains("consent id")
                ? "INVALID_CONSENT_ID"
                : "INVALID_DIAGNOSTIC_LIMIT";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        code,
                        msg,
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<EnforcementErrorResponse> handleMalformedPayload(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.VALIDATION_FAILURE;
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        "MALFORMED_REQUEST_PAYLOAD",
                        "Request payload JSON is malformed or contains invalid field types",
                        "",
                        "",
                        category.name(),
                        category.retryable(),
                        traceId,
                        resolvedTraceparent
                ));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<EnforcementErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
        String traceId = ConsentScopeTelemetryEvent.extractTraceId(resolvedTraceparent);
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.VALIDATION_FAILURE;
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new EnforcementErrorResponse(
                        "INVALID_QUERY_PARAMETER",
                        "Invalid parameter value for " + ex.getName(),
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
            ConsentObservabilityDisabledException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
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
            ConsentIdempotencyDisabledException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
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

    @ExceptionHandler(ConsentInputValidationDisabledException.class)
    public ResponseEntity<EnforcementErrorResponse> handleInputValidationDisabled(
            ConsentInputValidationDisabledException ex,
            HttpServletRequest request
    ) {
        String resolvedTraceparent = resolveRequestTraceparent(request);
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

    private static String resolveExceptionTraceparent(String traceparent) {
        return ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
    }

    private static String resolveRequestTraceparent(HttpServletRequest request) {
        String raw = request == null ? null : request.getHeader(TRACEPARENT_HEADER);
        return ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(raw);
    }

    private static String resolveTraceparentForService(String rawTraceparent, String resolvedTraceparent) {
        if (rawTraceparent == null || rawTraceparent.isBlank()) {
            return resolvedTraceparent;
        }
        return rawTraceparent;
    }

    private static Long parseIfMatchVersion(String ifMatch, String traceparent) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return null;
        }
        if (ConsentInputValidator.containsControlChar(ifMatch) || ifMatch.length() > MAX_IF_MATCH_LENGTH) {
            throw new ConsentScopeEnforcementException(
                    "INVALID_VERSION_HEADER", "Malformed If-Match consent version header", "", "", traceparent);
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

    public record InputValidationRequest(
            String operation,
            String requestedScope,
            String accountId,
            Long expectedVersion
    ) {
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
            List<ConsentScopeAuditEntry> entries
    ) {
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
