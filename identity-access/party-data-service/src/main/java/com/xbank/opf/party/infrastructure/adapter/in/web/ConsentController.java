package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import java.time.Duration;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/sca")
public class ConsentController {
    private final ManageConsentUseCase manageConsentUseCase;

    public ConsentController(ManageConsentUseCase manageConsentUseCase) {
        this.manageConsentUseCase = manageConsentUseCase;
    }

    @PostMapping("/consent")
    public ResponseEntity<ConsentResponse> generateConsent(
            @RequestBody(required = false) ConsentCreateRequest request
    ) {
        ConsentCreateRequest createRequest = request == null ? ConsentCreateRequest.defaults() : request;
        Consent consent = manageConsentUseCase.createConsent(createRequest.scope(), createRequest.ttl());
        return ResponseEntity.status(HttpStatus.CREATED).body(ConsentResponse.from(consent));
    }

    @GetMapping("/consent/{consentId}")
    public ConsentResponse getConsent(@PathVariable String consentId) {
        return ConsentResponse.from(manageConsentUseCase.getConsent(consentId));
    }

    @PostMapping("/consent/{consentId}/authorize")
    public ConsentResponse authorizeConsent(@PathVariable String consentId) {
        return ConsentResponse.from(manageConsentUseCase.authorizeConsent(consentId));
    }

    @PostMapping("/consent/{consentId}/validate")
    public ConsentResponse validateConsent(
            @PathVariable String consentId,
            @RequestBody ScopeValidationRequest request
    ) {
        return ConsentResponse.from(manageConsentUseCase.validateAuthorizedConsent(consentId, request.scope()));
    }

    @DeleteMapping("/consent/{consentId}")
    public ConsentResponse revokeConsent(@PathVariable String consentId) {
        return ConsentResponse.from(manageConsentUseCase.revokeConsent(consentId));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleNotFound(ConsentNotFoundException exception) {
        return new ErrorResponse("CONSENT_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler({InvalidConsentScopeException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(RuntimeException exception) {
        return new ErrorResponse("INVALID_CONSENT_REQUEST", exception.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleInvalidState(ConsentStateException exception) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", exception.getMessage());
    }

    public record ConsentCreateRequest(String scope, Long ttlMinutes) {
        static ConsentCreateRequest defaults() {
            return new ConsentCreateRequest(null, null);
        }

        Duration ttl() {
            if (ttlMinutes == null) {
                return null;
            }
            if (ttlMinutes <= 0) {
                throw new IllegalArgumentException("ttlMinutes must be positive");
            }
            return Duration.ofMinutes(ttlMinutes);
        }
    }

    public record ScopeValidationRequest(String scope) {
    }

    public record ConsentResponse(
            String consentId,
            String scope,
            String status,
            Instant createdAt,
            Instant expiresAt,
            Instant authorisedAt,
            Instant revokedAt,
            boolean requiresReauthentication
    ) {
        static ConsentResponse from(Consent consent) {
            return new ConsentResponse(
                    consent.consentId(),
                    consent.scope().asOAuthScope(),
                    consent.status().apiValue(),
                    consent.createdAt(),
                    consent.expiresAt(),
                    consent.authorisedAt(),
                    consent.revokedAt(),
                    consent.requiresReauthentication()
            );
        }
    }

    public record ErrorResponse(String code, String message) {
    }
}
