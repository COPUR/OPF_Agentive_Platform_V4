package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageConsentEventsActionsUseCase;
import com.xbank.opf.party.domain.model.ConsentActionAugmentResult;
import com.xbank.opf.party.domain.model.ConsentActionValidationResult;
import com.xbank.opf.party.domain.model.ConsentEventException;
import com.xbank.opf.party.domain.model.ConsentEventRecord;
import com.xbank.opf.party.domain.model.ConsentLifecycleEventResult;
import com.xbank.opf.party.domain.model.ConsentLifecycleOutboxEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-71: Ozone Connect v2.1 consent actions (validate, augment) and consent lifecycle events (POST/PATCH + outbox).
 */
@RestController
@RequestMapping("/consent")
public class OzoneConnectConsentEventsController {

    private final ManageConsentEventsActionsUseCase useCase;

    public OzoneConnectConsentEventsController(ManageConsentEventsActionsUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/action/validate")
    public ResponseEntity<ConsentActionValidationResult> validateConsentAction(
            @RequestBody(required = false) ConsentValidateActionRequest request
    ) {
        ConsentValidateActionRequest body = requireBody(request);
        ConsentActionValidationResult result = useCase.validateConsentAction(
                body.consentId(),
                body.tppClientId(),
                body.consentType(),
                body.permissions(),
                body.expirationDateTime(),
                body.currency()
        );
        HttpStatus status = result.accepted() ? HttpStatus.OK : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(result);
    }

    @PostMapping("/action/augment")
    public ResponseEntity<ConsentActionAugmentResult> augmentConsentAction(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ConsentAugmentActionRequest request
    ) {
        ConsentAugmentActionRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.augmentConsentAction(
                idempotencyKey,
                body.consentId(),
                body.tppClientId(),
                body.customerId(),
                body.consentType(),
                body.permissions(),
                body.accountIds(),
                body.lfiMetadata()
        ));
    }

    @PostMapping("/event")
    public ResponseEntity<ConsentLifecycleEventResult> postConsentEvent(
            @RequestBody(required = false) ConsentPostEventRequest request
    ) {
        ConsentPostEventRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.postConsentEvent(
                body.eventId(),
                body.consentId(),
                body.tppClientId(),
                body.consentType(),
                body.eventType(),
                body.permissions(),
                body.expiresAt(),
                body.reason(),
                body.occurredAt()
        ));
    }

    @PatchMapping("/event/{consentId}")
    public ResponseEntity<ConsentLifecycleEventResult> patchConsentEvent(
            @PathVariable String consentId,
            @RequestBody(required = false) ConsentPatchEventRequest request
    ) {
        ConsentPatchEventRequest body = requireBody(request);
        return ResponseEntity.ok(useCase.patchConsentEvent(
                body.eventId(),
                consentId,
                body.eventType(),
                body.expiresAt(),
                body.reason(),
                body.occurredAt()
        ));
    }

    @GetMapping("/event/{consentId}")
    public ResponseEntity<ConsentEventRecord> getConsentRecord(@PathVariable String consentId) {
        return ResponseEntity.ok(useCase.getConsentRecord(consentId));
    }

    @GetMapping("/events/outbox")
    public ResponseEntity<OutboxListResponse> listOutboxEvents(
            @RequestParam(defaultValue = "50") int limit
    ) {
        List<ConsentLifecycleOutboxEvent> items = useCase.listOutboxEvents(limit);
        return ResponseEntity.ok(new OutboxListResponse(items, items.size()));
    }

    @ExceptionHandler(ConsentEventException.class)
    public ResponseEntity<ErrorResponse> handleConsentEventException(ConsentEventException ex) {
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
            throw new ConsentEventException("INVALID_CONSENT_EVENT_REQUEST",
                    ConsentEventException.ErrorCategory.VALIDATION, "Request body is required");
        }
        return request;
    }

    public record ConsentValidateActionRequest(
            String consentId,
            String tppClientId,
            String consentType,
            List<String> permissions,
            Instant expirationDateTime,
            String currency
    ) {}

    public record ConsentAugmentActionRequest(
            String consentId,
            String tppClientId,
            String customerId,
            String consentType,
            List<String> permissions,
            List<String> accountIds,
            Map<String, String> lfiMetadata
    ) {}

    public record ConsentPostEventRequest(
            String eventId,
            String consentId,
            String tppClientId,
            String consentType,
            String eventType,
            List<String> permissions,
            Instant expiresAt,
            String reason,
            Instant occurredAt
    ) {}

    public record ConsentPatchEventRequest(
            String eventId,
            String eventType,
            Instant expiresAt,
            String reason,
            Instant occurredAt
    ) {}

    public record OutboxListResponse(List<ConsentLifecycleOutboxEvent> items, int count) {}

    public record ErrorResponse(String code, String message) {}
}
