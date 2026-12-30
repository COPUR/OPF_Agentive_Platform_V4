package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageInsuranceUseCase;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.InsuranceFeatureDisabledException;
import com.xbank.opf.party.domain.model.InsuranceIdempotencyConflictException;
import com.xbank.opf.party.domain.model.InsuranceLfiQuote;
import com.xbank.opf.party.domain.model.InsuranceLimitExceededException;
import com.xbank.opf.party.domain.model.InsurancePolicySummary;
import com.xbank.opf.party.domain.model.InsuranceQuoteRequest;
import com.xbank.opf.party.domain.model.InsuranceRequestNotFoundException;
import com.xbank.opf.party.domain.model.InsuranceSector;
import com.xbank.opf.party.domain.model.InsuranceStateConflictException;
import com.xbank.opf.party.domain.model.InsuranceWebhookEvent;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Open Finance OF-J4 Insurance comparison to issuance controller (OF-15, OF-16, OF-21):
 * consented policy reads with AES-256-GCM JWE premium payloads, multi-LFI quoting,
 * human-only quote acceptance (SR-01), and CloudEvents issuance webhook tracking.
 */
@RestController
public class InsuranceController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final ManageInsuranceUseCase manageInsuranceUseCase;

    public InsuranceController(ManageInsuranceUseCase manageInsuranceUseCase) {
        this.manageInsuranceUseCase = manageInsuranceUseCase;
    }

    @GetMapping("/open-banking/v3.1/insurance/policies")
    public ResponseEntity<PolicyListResponse> listPolicies(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<PolicyResponse> items = manageInsuranceUseCase.listPolicies(consentId).stream()
                .map(PolicyResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new PolicyListResponse(items, items.size()));
    }

    @PostMapping("/open-banking/v3.1/insurance/quotes")
    public ResponseEntity<QuoteRequestResponse> requestQuotes(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody QuoteRequestPayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Insurance quote payload is required");
        }
        InsuranceQuoteRequest result = manageInsuranceUseCase.requestQuotes(
                consentId,
                idempotencyKey,
                request.sector(),
                request.coverageDetails(),
                request.sumInsured(),
                request.currency(),
                request.lfiIds()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(QuoteRequestResponse.from(result));
    }

    @GetMapping("/open-banking/v3.1/insurance/quotes/{quoteRequestId}")
    public ResponseEntity<QuoteRequestResponse> getQuoteRequest(
            @PathVariable String quoteRequestId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        InsuranceQuoteRequest result = manageInsuranceUseCase.getQuoteRequest(consentId, quoteRequestId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(QuoteRequestResponse.from(result));
    }

    @GetMapping("/open-banking/v3.1/insurance/quotes")
    public ResponseEntity<QuoteRequestListResponse> listQuoteRequests(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<QuoteRequestResponse> items = manageInsuranceUseCase.listQuoteRequests(consentId).stream()
                .map(QuoteRequestResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new QuoteRequestListResponse(items, items.size()));
    }

    @PostMapping("/internal/sca/insurance/quotes/{quoteRequestId}/accept")
    public ResponseEntity<QuoteRequestResponse> acceptQuote(
            @PathVariable String quoteRequestId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody AcceptQuotePayload request,
            Authentication authentication
    ) {
        if (request == null || request.quoteId() == null || request.quoteId().isBlank()) {
            throw new IllegalArgumentException("quoteId is required for human acceptance");
        }
        String humanSubject = resolveAuthenticatedSubject(authentication);
        InsuranceQuoteRequest updated = manageInsuranceUseCase.acceptQuote(
                quoteRequestId, request.quoteId(), humanSubject);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(QuoteRequestResponse.from(updated));
    }

    @PostMapping("/internal/sca/insurance/webhooks/issuance")
    public ResponseEntity<QuoteRequestResponse> recordIssuanceWebhook(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @RequestBody IssuanceWebhookPayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Issuance webhook payload is required");
        }
        InsuranceQuoteRequest updated = manageInsuranceUseCase.recordIssuanceWebhook(
                request.quoteRequestId(),
                request.eventId(),
                request.issuedPolicyNumber(),
                traceparent
        );
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(QuoteRequestResponse.from(updated));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleConsentNotFound(ConsentNotFoundException ex) {
        return new ErrorResponse("CONSENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(InsuranceRequestNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleQuoteNotFound(InsuranceRequestNotFoundException ex) {
        return new ErrorResponse("INSURANCE_REQUEST_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConsentState(ConsentStateException ex) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InsuranceStateConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleStateConflict(InsuranceStateConflictException ex) {
        return new ErrorResponse("INSURANCE_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InsuranceIdempotencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleIdempotencyConflict(InsuranceIdempotencyConflictException ex) {
        return new ErrorResponse("IDEMPOTENCY_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InvalidConsentScopeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleInsufficientScope(InvalidConsentScopeException ex) {
        return new ErrorResponse("CONSENT_SCOPE_INSUFFICIENT", ex.getMessage());
    }

    @ExceptionHandler(InsuranceLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(InsuranceLimitExceededException ex) {
        return new ErrorResponse("INSURANCE_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(InsuranceFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleFeatureDisabled(InsuranceFeatureDisabledException ex) {
        return new ErrorResponse("INSURANCE_FEATURE_DISABLED", ex.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(Exception ex) {
        return new ErrorResponse("INVALID_INSURANCE_REQUEST", ex.getMessage());
    }

    private static String resolveAuthenticatedSubject(Authentication authentication) {
        if (authentication == null) {
            throw new IllegalArgumentException("Authenticated human subject is required to accept quotes");
        }
        String candidate = authentication instanceof JwtAuthenticationToken jwtAuth
                && jwtAuth.getToken().getSubject() != null
                && !jwtAuth.getToken().getSubject().isBlank()
                ? jwtAuth.getToken().getSubject()
                : authentication.getName();
        if (candidate == null || candidate.isBlank()) {
            throw new IllegalArgumentException("Authenticated human subject is required to accept quotes");
        }
        return candidate;
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record QuoteRequestPayload(
            InsuranceSector sector,
            String coverageDetails,
            BigDecimal sumInsured,
            String currency,
            List<String> lfiIds
    ) {
    }

    public record AcceptQuotePayload(String quoteId) {
    }

    public record IssuanceWebhookPayload(
            String eventId,
            String quoteRequestId,
            String issuedPolicyNumber
    ) {
    }

    public record PolicyResponse(
            String policyId,
            String consentId,
            String holderId,
            String lfiId,
            String sector,
            String policyNumber,
            String status,
            String premiumDataJwe,
            Instant expiresAt
    ) {
        static PolicyResponse from(InsurancePolicySummary policy) {
            return new PolicyResponse(
                    policy.policyId(),
                    policy.consentId(),
                    policy.holderId(),
                    policy.lfiId(),
                    policy.sector().name(),
                    policy.policyNumber(),
                    policy.status(),
                    policy.premiumDataJwe(),
                    policy.expiresAt()
            );
        }
    }

    public record PolicyListResponse(List<PolicyResponse> items, int count) {
    }

    public record LfiQuoteResponse(
            String quoteId,
            String lfiId,
            String sector,
            BigDecimal annualPremium,
            String currency,
            String coverageSummary,
            String premiumDataJwe,
            Instant validUntil
    ) {
        static LfiQuoteResponse from(InsuranceLfiQuote quote) {
            return new LfiQuoteResponse(
                    quote.quoteId(),
                    quote.lfiId(),
                    quote.sector().name(),
                    quote.annualPremium(),
                    quote.currency(),
                    quote.coverageSummary(),
                    quote.premiumDataJwe(),
                    quote.validUntil()
            );
        }
    }

    public record WebhookEventResponse(
            String eventId,
            String ceId,
            String ceType,
            String traceparent,
            String hmacSignature,
            String deliveryStatus,
            int attemptCount,
            Instant emittedAt
    ) {
        static WebhookEventResponse from(InsuranceWebhookEvent event) {
            return new WebhookEventResponse(
                    event.eventId(),
                    event.ceId(),
                    event.ceType(),
                    event.traceparent(),
                    event.hmacSignature(),
                    event.deliveryStatus(),
                    event.attemptCount(),
                    event.emittedAt()
            );
        }
    }

    public record QuoteRequestResponse(
            String quoteRequestId,
            String consentId,
            String idempotencyKey,
            String sector,
            String coverageDetails,
            BigDecimal sumInsured,
            String currency,
            List<LfiQuoteResponse> quotes,
            String bestQuoteId,
            String acceptedQuoteId,
            String acceptedBy,
            String issuedPolicyNumber,
            String status,
            List<WebhookEventResponse> webhookEvents,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        static QuoteRequestResponse from(InsuranceQuoteRequest req) {
            return new QuoteRequestResponse(
                    req.quoteRequestId(),
                    req.consentId(),
                    req.idempotencyKey(),
                    req.sector().name(),
                    req.coverageDetails(),
                    req.sumInsured(),
                    req.currency(),
                    req.quotes().stream().map(LfiQuoteResponse::from).toList(),
                    req.bestQuoteId(),
                    req.acceptedQuoteId(),
                    req.acceptedBy(),
                    req.issuedPolicyNumber(),
                    req.status().name(),
                    req.webhookEvents().stream().map(WebhookEventResponse::from).toList(),
                    req.version(),
                    req.createdAt(),
                    req.updatedAt()
            );
        }
    }

    public record QuoteRequestListResponse(List<QuoteRequestResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
