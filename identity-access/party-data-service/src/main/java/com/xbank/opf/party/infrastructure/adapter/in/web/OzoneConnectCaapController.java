package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageCaapOperationsUseCase;
import com.xbank.opf.party.domain.model.CaapAugmentedConsent;
import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapConsentValidationResult;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapDecryptedPiiResult;
import com.xbank.opf.party.domain.model.CaapException;
import com.xbank.opf.party.domain.model.CaapRegistration;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * OPF-70: UAE Open Finance Ozone Connect CAAP v2.1 LFI operations controller.
 */
@RestController
@RequestMapping("/internal/ozone-connect/caap/v2.1")
public class OzoneConnectCaapController {

    private final ManageCaapOperationsUseCase useCase;

    public OzoneConnectCaapController(ManageCaapOperationsUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/registrations/initialise")
    public ResponseEntity<CaapRegistration> initialiseRegistration(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) RegisterInitialiseRequest request
    ) {
        RegisterInitialiseRequest body = requireBody(request);
        CaapRegistration created = useCase.initialiseRegistration(
                idempotencyKey, body.customerId(), body.lfiOrganisationId(), body.assuranceMethod());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/registrations/{registrationId}/complete")
    public ResponseEntity<CaapRegistration> completeRegistration(
            @PathVariable String registrationId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) RegisterCompleteRequest request
    ) {
        RegisterCompleteRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.completeRegistration(idempotencyKey, registrationId, body.assuranceReference()));
    }

    @PostMapping("/registrations/{registrationId}/deregister")
    public ResponseEntity<CaapRegistration> deregister(
            @PathVariable String registrationId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) DeregisterRequest request
    ) {
        DeregisterRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.deregister(idempotencyKey, registrationId, body.reason()));
    }

    @PostMapping("/consents/{consentId}/augment")
    public ResponseEntity<CaapAugmentedConsent> augmentConsent(
            @PathVariable String consentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ConsentAugmentRequest request
    ) {
        ConsentAugmentRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.augmentConsent(
                idempotencyKey, consentId, body.customerId(), body.selectedAccountIds(), body.selectedPolicyIds()));
    }

    @PostMapping("/consents/{consentId}/validate")
    public ResponseEntity<CaapConsentValidationResult> validateConsent(
            @PathVariable String consentId,
            @RequestBody(required = false) ConsentValidateRequest request
    ) {
        ConsentValidateRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.validateConsent(consentId, body.customerId()));
    }

    @PostMapping("/challenges/initialise")
    public ResponseEntity<CaapChallenge> initialiseChallenge(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ChallengeInitialiseRequest request
    ) {
        ChallengeInitialiseRequest body = requireBody(request);
        CaapChallenge created = useCase.initialiseChallenge(
                idempotencyKey, body.consentId(), body.customerId(), body.challengeChannel());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/challenges/{challengeId}")
    public ResponseEntity<CaapChallenge> queryChallenge(@PathVariable String challengeId) {
        return ResponseEntity.ok(useCase.queryChallenge(challengeId));
    }

    @PostMapping("/challenges/{challengeId}/complete")
    public ResponseEntity<CaapChallenge> completeChallenge(
            @PathVariable String challengeId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ChallengeCompleteRequest request
    ) {
        ChallengeCompleteRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.completeChallenge(
                idempotencyKey, challengeId, body.outcome(), body.verificationAssertion()));
    }

    @PostMapping("/pii/decrypt")
    public ResponseEntity<CaapDecryptedPiiResult> decryptPii(@RequestBody(required = false) PiiDecryptRequest request) {
        PiiDecryptRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.decryptPii(body.compactJwe(), body.purpose()));
    }

    @GetMapping("/customers/{customerId}/holdings")
    public ResponseEntity<CaapHoldingsResponse> listCustomerHoldings(
            @PathVariable String customerId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        List<CaapCustomerHolding> items = useCase.listCustomerHoldings(customerId, limit);
        return ResponseEntity.ok(new CaapHoldingsResponse(items, items.size()));
    }

    @ExceptionHandler(CaapException.class)
    public ResponseEntity<ErrorResponse> handleCaapException(CaapException ex) {
        HttpStatus status = switch (ex.category()) {
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case LIMIT_EXCEEDED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case FEATURE_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private static <T> T requireBody(T request) {
        if (request == null) {
            throw new CaapException("INVALID_CAAP_REQUEST", CaapException.ErrorCategory.VALIDATION,
                    "Request body is required");
        }
        return request;
    }

    public record RegisterInitialiseRequest(String customerId, String lfiOrganisationId, String assuranceMethod) {}

    public record RegisterCompleteRequest(String assuranceReference) {}

    public record DeregisterRequest(String reason) {}

    public record ConsentAugmentRequest(
            String customerId,
            List<String> selectedAccountIds,
            List<String> selectedPolicyIds
    ) {}

    public record ConsentValidateRequest(String customerId) {}

    public record ChallengeInitialiseRequest(String consentId, String customerId, String challengeChannel) {}

    public record ChallengeCompleteRequest(String outcome, String verificationAssertion) {}

    public record PiiDecryptRequest(String compactJwe, String purpose) {}

    public record CaapHoldingsResponse(List<CaapCustomerHolding> items, int count) {}

    public record ErrorResponse(String code, String message) {}
}
