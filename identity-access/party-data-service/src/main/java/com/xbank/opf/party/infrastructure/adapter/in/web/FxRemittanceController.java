package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageFxRemittanceUseCase;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxFeatureDisabledException;
import com.xbank.opf.party.domain.model.FxIdempotencyConflictException;
import com.xbank.opf.party.domain.model.FxLimitExceededException;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.domain.model.FxRemittance;
import com.xbank.opf.party.domain.model.FxRemittanceStatus;
import com.xbank.opf.party.domain.model.FxRequestNotFoundException;
import com.xbank.opf.party.domain.model.FxStateConflictException;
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
 * Open Finance OF-J5 FX Remittance controller (Nebras v2.2, OF-17):
 * beneficiary onboarding, guaranteed FX quotes, threshold-gated remittance execution,
 * human-only HITL approval (SR-01), and bounded remittance history reads.
 */
@RestController
public class FxRemittanceController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final ManageFxRemittanceUseCase manageFxRemittanceUseCase;

    public FxRemittanceController(ManageFxRemittanceUseCase manageFxRemittanceUseCase) {
        this.manageFxRemittanceUseCase = manageFxRemittanceUseCase;
    }

    @PostMapping("/open-banking/v3.1/fx/onboarding")
    public ResponseEntity<OnboardingResponse> onboardBeneficiary(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody OnboardingPayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("FX onboarding payload is required");
        }
        FxBeneficiaryOnboarding onboarding = manageFxRemittanceUseCase.onboardBeneficiary(
                consentId,
                request.corridor(),
                request.beneficiaryName(),
                request.beneficiaryAccount(),
                request.kycTier()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(OnboardingResponse.from(onboarding));
    }

    @PostMapping("/open-banking/v3.1/fx/quotes")
    public ResponseEntity<QuoteResponse> requestQuote(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody QuotePayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("FX quote payload is required");
        }
        FxQuote quote = manageFxRemittanceUseCase.requestQuote(
                consentId,
                idempotencyKey,
                request.corridor(),
                request.sourceCurrency(),
                request.targetCurrency(),
                request.sourceAmount()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(QuoteResponse.from(quote));
    }

    @PostMapping("/open-banking/v3.1/fx/remittances")
    public ResponseEntity<RemittanceResponse> executeRemittance(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody ExecuteRemittancePayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("FX remittance payload is required");
        }
        FxRemittance remittance = manageFxRemittanceUseCase.executeRemittance(
                consentId,
                idempotencyKey,
                request.onboardingId(),
                request.quoteId(),
                request.purposeCode()
        );
        HttpStatus status = remittance.status() == FxRemittanceStatus.AWAITING_HITL
                ? HttpStatus.ACCEPTED
                : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(RemittanceResponse.from(remittance));
    }

    @GetMapping("/open-banking/v3.1/fx/remittances/{remittanceId}")
    public ResponseEntity<RemittanceResponse> getRemittance(
            @PathVariable String remittanceId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        FxRemittance remittance = manageFxRemittanceUseCase.getRemittance(consentId, remittanceId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(RemittanceResponse.from(remittance));
    }

    @GetMapping("/open-banking/v3.1/fx/remittances")
    public ResponseEntity<RemittanceListResponse> listRemittances(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<RemittanceResponse> items = manageFxRemittanceUseCase.listRemittances(consentId).stream()
                .map(RemittanceResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new RemittanceListResponse(items, items.size()));
    }

    @PostMapping("/internal/sca/fx/remittances/{remittanceId}/hitl-approve")
    public ResponseEntity<RemittanceResponse> approveHitl(
            @PathVariable String remittanceId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            Authentication authentication
    ) {
        String operatorSubject = resolveAuthenticatedSubject(authentication);
        FxRemittance updated = manageFxRemittanceUseCase.approveRemittanceHitl(remittanceId, operatorSubject);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(RemittanceResponse.from(updated));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleConsentNotFound(ConsentNotFoundException ex) {
        return new ErrorResponse("CONSENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(FxRequestNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleFxNotFound(FxRequestNotFoundException ex) {
        return new ErrorResponse("FX_REQUEST_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConsentState(ConsentStateException ex) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(FxStateConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleStateConflict(FxStateConflictException ex) {
        return new ErrorResponse("FX_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(FxIdempotencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleIdempotencyConflict(FxIdempotencyConflictException ex) {
        return new ErrorResponse("IDEMPOTENCY_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InvalidConsentScopeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleInsufficientScope(InvalidConsentScopeException ex) {
        return new ErrorResponse("CONSENT_SCOPE_INSUFFICIENT", ex.getMessage());
    }

    @ExceptionHandler(FxLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(FxLimitExceededException ex) {
        return new ErrorResponse("FX_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(FxFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleFeatureDisabled(FxFeatureDisabledException ex) {
        return new ErrorResponse("FX_FEATURE_DISABLED", ex.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(Exception ex) {
        return new ErrorResponse("INVALID_FX_REQUEST", ex.getMessage());
    }

    private static String resolveAuthenticatedSubject(Authentication authentication) {
        if (authentication == null) {
            throw new IllegalArgumentException("Authenticated human subject is required for FX HITL approval");
        }
        String candidate = authentication instanceof JwtAuthenticationToken jwtAuth
                && jwtAuth.getToken().getSubject() != null
                && !jwtAuth.getToken().getSubject().isBlank()
                ? jwtAuth.getToken().getSubject()
                : authentication.getName();
        if (candidate == null || candidate.isBlank()) {
            throw new IllegalArgumentException("Authenticated human subject is required for FX HITL approval");
        }
        return candidate;
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record OnboardingPayload(
            String corridor,
            String beneficiaryName,
            String beneficiaryAccount,
            String kycTier
    ) {
    }

    public record QuotePayload(
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal sourceAmount
    ) {
    }

    public record ExecuteRemittancePayload(
            String onboardingId,
            String quoteId,
            String purposeCode
    ) {
    }

    public record OnboardingResponse(
            String onboardingId,
            String consentId,
            String corridor,
            String beneficiaryName,
            String beneficiaryAccount,
            String kycTier,
            String status,
            Instant createdAt
    ) {
        static OnboardingResponse from(FxBeneficiaryOnboarding onboarding) {
            return new OnboardingResponse(
                    onboarding.onboardingId(),
                    onboarding.consentId(),
                    onboarding.corridor(),
                    onboarding.beneficiaryName(),
                    onboarding.beneficiaryAccount(),
                    onboarding.kycTier(),
                    onboarding.status(),
                    onboarding.createdAt()
            );
        }
    }

    public record QuoteResponse(
            String quoteId,
            String consentId,
            String idempotencyKey,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal sourceAmount,
            BigDecimal exchangeRate,
            BigDecimal targetAmount,
            BigDecimal feeAmount,
            String nebrasSpecVersion,
            String status,
            Instant expiresAt,
            Instant createdAt
    ) {
        static QuoteResponse from(FxQuote quote) {
            return new QuoteResponse(
                    quote.quoteId(),
                    quote.consentId(),
                    quote.idempotencyKey(),
                    quote.corridor(),
                    quote.sourceCurrency(),
                    quote.targetCurrency(),
                    quote.sourceAmount(),
                    quote.exchangeRate(),
                    quote.targetAmount(),
                    quote.feeAmount(),
                    quote.nebrasSpecVersion(),
                    quote.status(),
                    quote.expiresAt(),
                    quote.createdAt()
            );
        }
    }

    public record RemittanceResponse(
            String remittanceId,
            String consentId,
            String idempotencyKey,
            String onboardingId,
            String quoteId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal sourceAmount,
            BigDecimal targetAmount,
            String purposeCode,
            boolean hitlRequired,
            String hitlApprovedBy,
            String nebrasReceiptId,
            String status,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        static RemittanceResponse from(FxRemittance remittance) {
            return new RemittanceResponse(
                    remittance.remittanceId(),
                    remittance.consentId(),
                    remittance.idempotencyKey(),
                    remittance.onboardingId(),
                    remittance.quoteId(),
                    remittance.corridor(),
                    remittance.sourceCurrency(),
                    remittance.targetCurrency(),
                    remittance.sourceAmount(),
                    remittance.targetAmount(),
                    remittance.purposeCode(),
                    remittance.hitlRequired(),
                    remittance.hitlApprovedBy(),
                    remittance.nebrasReceiptId(),
                    remittance.status().name(),
                    remittance.version(),
                    remittance.createdAt(),
                    remittance.updatedAt()
            );
        }
    }

    public record RemittanceListResponse(List<RemittanceResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
