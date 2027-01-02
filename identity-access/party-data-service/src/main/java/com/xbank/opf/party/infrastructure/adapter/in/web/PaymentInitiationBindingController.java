package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.PaymentAuditQueryDisabledException;
import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilityDisabledException;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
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
 * Open Finance PISP single-use payment initiation consent binding, idempotency, replay protection,
 * tamper-evident audit trail, and operational observability diagnostics controller (OPF-131 / OPF-136 / OPF-148).
 */
@RestController
@RequestMapping("/open-banking/v3.1/pisp/consents")
public class PaymentInitiationBindingController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";
    private static final String AUDIT_VERIFIED_HEADER = "X-Audit-Chain-Verified";
    private static final String TRACEPARENT_HEADER = "traceparent";
    private static final String FAILURE_CATEGORY_HEADER = "X-Payment-Failure-Category";
    private static final String RETRYABLE_HEADER = "X-Payment-Retryable";
    private static final String OBSERVABILITY_HEALTH_HEADER = "X-Observability-Health";

    private final BindPaymentInitiationConsentUseCase useCase;

    public PaymentInitiationBindingController(BindPaymentInitiationConsentUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/{consentId}/payments")
    public ResponseEntity<PaymentReceiptResponse> initiatePayment(
            @PathVariable String consentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent,
            @RequestBody(required = false) PaymentInitiationPayload payload,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        Jwt jwt = extractJwt(authentication);
        String clientId = extractClientId(jwt);
        String boundConsentId = jwt == null ? null : jwt.getClaimAsString("consent_id");

        PaymentInitiationBindingRequest domainRequest = new PaymentInitiationBindingRequest(
                consentId,
                idempotencyKey,
                payload == null ? null : payload.creditorAccount(),
                payload == null ? null : payload.amount(),
                payload == null ? null : payload.currency(),
                clientId,
                boundConsentId,
                resolvedInteraction,
                resolvedTraceparent
        );

        PaymentInitiationReceipt receipt = useCase.initiatePayment(domainRequest);
        HttpStatus status = receipt.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(REPLAY_HEADER, Boolean.toString(receipt.idempotentReplay()))
                .header(AUDIT_HASH_HEADER, receipt.auditHash())
                .body(PaymentReceiptResponse.from(receipt));
    }

    @GetMapping("/{consentId}/audit-trail")
    public ResponseEntity<AuditTrailResponse> getAuditTrail(
            @PathVariable String consentId,
            @RequestParam(value = "idempotencyKey", required = false) String idempotencyKey,
            @RequestParam(value = "outcome", required = false) String outcome,
            @RequestParam(value = "interactionId", required = false) String filterInteractionId,
            @RequestParam(value = "afterSequence", required = false) Long afterSequence,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        PaymentConsentBindingAuditRecord.Outcome parsedOutcome = parseOutcomeFilter(outcome);
        int effectiveLimit = limit == null ? useCase.maxAuditQueryItems() : limit;
        PaymentBindingAuditPage page = useCase.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        consentId,
                        parsedOutcome,
                        idempotencyKey,
                        filterInteractionId,
                        afterSequence,
                        effectiveLimit),
                resolvedTraceparent
        );
        List<PaymentConsentBindingAuditRecord> entries = page.entries();
        String responseHeadHash = entries.isEmpty()
                ? PaymentConsentBindingAuditRecord.GENESIS_HASH
                : entries.get(entries.size() - 1).entryHash();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, responseHeadHash)
                .header(AUDIT_VERIFIED_HEADER, Boolean.toString(page.chainVerified()))
                .body(new AuditTrailResponse(
                        consentId,
                        page.chainVerified(),
                        entries.size(),
                        entries,
                        page.totalMatching(),
                        page.truncated(),
                        page.anchorSequence(),
                        page.headSequence(),
                        page.headHash()
                ));
    }

    @GetMapping("/{consentId}/audit-trail/verify")
    public ResponseEntity<PaymentBindingAuditVerificationReport> verifyAuditTrail(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        PaymentBindingAuditVerificationReport report = useCase.verifyAuditTrail(consentId, resolvedTraceparent);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(AUDIT_HASH_HEADER, report.headHash())
                .header(AUDIT_VERIFIED_HEADER, Boolean.toString(report.chainVerified()))
                .body(report);
    }

    @GetMapping("/diagnostics")
    public ResponseEntity<PaymentBindingObservabilitySnapshot> getObservabilityDiagnostics(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        PaymentBindingObservabilitySnapshot snapshot = useCase.getObservabilityDiagnostics();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(OBSERVABILITY_HEALTH_HEADER, snapshot.healthStatus())
                .body(snapshot);
    }

    @GetMapping("/{consentId}/diagnostics/failures")
    public ResponseEntity<PaymentFailureDiagnosticsResponse> getPaymentFailureDiagnostics(
            @PathVariable String consentId,
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = TRACEPARENT_HEADER, required = false) String traceparent
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        List<PaymentBindingTelemetryEvent> failures = useCase.getRecentFailures(consentId, limit);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .body(new PaymentFailureDiagnosticsResponse(consentId, limit, failures.size(), failures));
    }

    @ExceptionHandler(PaymentConsentBindingException.class)
    public ResponseEntity<BindingErrorResponse> handleBindingDenied(PaymentConsentBindingException ex) {
        HttpStatus status = ex.isConflict() ? HttpStatus.CONFLICT : HttpStatus.FORBIDDEN;
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(ex.traceparent());
        String traceId = PaymentBindingTelemetryEvent.extractTraceId(resolvedTraceparent);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, ex.failureCategory().name())
                .header(RETRYABLE_HEADER, Boolean.toString(ex.retryable()));
        if (ex.entryHash() != null && !ex.entryHash().isBlank()) {
            builder.header(AUDIT_HASH_HEADER, ex.entryHash());
        }
        return builder.body(new BindingErrorResponse(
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

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<BindingErrorResponse> handleInvalidDiagnosticArgument(IllegalArgumentException ex) {
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = PaymentBindingTelemetryEvent.extractTraceId(resolvedTraceparent);
        PaymentBindingFailureCategory category = PaymentBindingFailureCategory.VALIDATION_FAILURE;
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new BindingErrorResponse(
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

    @ExceptionHandler(PaymentBindingObservabilityDisabledException.class)
    public ResponseEntity<BindingErrorResponse> handleObservabilityDisabled(
            PaymentBindingObservabilityDisabledException ex
    ) {
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String traceId = PaymentBindingTelemetryEvent.extractTraceId(resolvedTraceparent);
        PaymentBindingFailureCategory category = PaymentBindingFailureCategory.SYSTEM_FAILURE;
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new BindingErrorResponse(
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

    @ExceptionHandler(PaymentAuditQueryDisabledException.class)
    public ResponseEntity<BindingErrorResponse> handleAuditQueryDisabled(
            PaymentAuditQueryDisabledException ex
    ) {
        String resolvedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(ex.traceparent());
        String traceId = PaymentBindingTelemetryEvent.extractTraceId(resolvedTraceparent);
        PaymentBindingFailureCategory category = PaymentBindingFailureCategory.SYSTEM_FAILURE;
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(TRACEPARENT_HEADER, resolvedTraceparent)
                .header(FAILURE_CATEGORY_HEADER, category.name())
                .header(RETRYABLE_HEADER, Boolean.toString(category.retryable()))
                .body(new BindingErrorResponse(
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

    private static PaymentConsentBindingAuditRecord.Outcome parseOutcomeFilter(String outcome) {
        if (outcome == null || outcome.isBlank()) {
            return null;
        }
        try {
            return PaymentConsentBindingAuditRecord.Outcome.valueOf(
                    outcome.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("outcome filter must be GRANTED, IDEMPOTENT_REPLAY, or DENIED");
        }
    }

    private static Jwt extractJwt(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth && authentication.isAuthenticated()) {
            return jwtAuth.getToken();
        }
        return null;
    }

    private static String extractClientId(Jwt jwt) {
        if (jwt == null) {
            return null;
        }
        String clientId = jwt.getClaimAsString("client_id");
        if (clientId != null && !clientId.isBlank()) {
            return clientId.trim();
        }
        String azp = jwt.getClaimAsString("azp");
        if (azp != null && !azp.isBlank()) {
            return azp.trim();
        }
        return jwt.getSubject();
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record PaymentInitiationPayload(String creditorAccount, BigDecimal amount, String currency) {
    }

    public record PaymentReceiptResponse(
            String paymentId,
            String consentId,
            String idempotencyKey,
            String creditorAccount,
            BigDecimal amount,
            String currency,
            String status,
            boolean idempotentReplay,
            String auditId,
            long auditSequence,
            String auditHash,
            Instant initiatedAt
    ) {
        static PaymentReceiptResponse from(PaymentInitiationReceipt receipt) {
            return new PaymentReceiptResponse(
                    receipt.paymentId(),
                    receipt.consentId(),
                    receipt.idempotencyKey(),
                    receipt.creditorAccount(),
                    receipt.amount(),
                    receipt.currency(),
                    receipt.status(),
                    receipt.idempotentReplay(),
                    receipt.auditId(),
                    receipt.auditSequence(),
                    receipt.auditHash(),
                    receipt.initiatedAt()
            );
        }
    }

    public record AuditTrailResponse(
            String consentId,
            boolean chainVerified,
            int count,
            List<PaymentConsentBindingAuditRecord> entries,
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
                List<PaymentConsentBindingAuditRecord> entries
        ) {
            this(consentId, chainVerified, count, entries, count, false, 0L, 0L, PaymentConsentBindingAuditRecord.GENESIS_HASH);
        }
    }

    public record PaymentFailureDiagnosticsResponse(
            String consentId,
            int limit,
            int count,
            List<PaymentBindingTelemetryEvent> failures
    ) {
    }

    public record BindingErrorResponse(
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
}
