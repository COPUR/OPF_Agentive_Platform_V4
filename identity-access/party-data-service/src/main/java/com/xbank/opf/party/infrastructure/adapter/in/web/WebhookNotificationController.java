package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageWebhooksUseCase;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.model.WebhookDelivery;
import com.xbank.opf.party.domain.model.WebhookDeliveryStatus;
import com.xbank.opf.party.domain.model.WebhookFeatureDisabledException;
import com.xbank.opf.party.domain.model.WebhookIdempotencyConflictException;
import com.xbank.opf.party.domain.model.WebhookLimitExceededException;
import com.xbank.opf.party.domain.model.WebhookNotFoundException;
import com.xbank.opf.party.domain.model.WebhookStateConflictException;
import com.xbank.opf.party.domain.model.WebhookSubscription;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * Open Finance OF-21 Signed Webhooks and Event Notifications controller:
 * HTTPS subscription registration, HMAC-SHA256 CloudEvents dispatch, exponential retry, and DLQ.
 */
@RestController
public class WebhookNotificationController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final ManageWebhooksUseCase manageWebhooksUseCase;

    public WebhookNotificationController(ManageWebhooksUseCase manageWebhooksUseCase) {
        this.manageWebhooksUseCase = manageWebhooksUseCase;
    }

    @PostMapping("/open-banking/v3.1/webhooks/subscriptions")
    public ResponseEntity<SubscriptionResponse> registerSubscription(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody SubscriptionPayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Webhook subscription payload is required");
        }
        WebhookSubscription sub = manageWebhooksUseCase.registerSubscription(
                consentId,
                idempotencyKey,
                request.callbackUrl(),
                request.eventTypes(),
                request.signingKeyAlias()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(SubscriptionResponse.from(sub));
    }

    @GetMapping("/open-banking/v3.1/webhooks/subscriptions")
    public ResponseEntity<SubscriptionListResponse> listSubscriptions(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<SubscriptionResponse> items = manageWebhooksUseCase.listSubscriptions(consentId).stream()
                .map(SubscriptionResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new SubscriptionListResponse(items, items.size()));
    }

    @GetMapping("/open-banking/v3.1/webhooks/deliveries")
    public ResponseEntity<DeliveryListResponse> listDeliveries(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<DeliveryResponse> items = manageWebhooksUseCase.listDeliveries(consentId).stream()
                .map(DeliveryResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new DeliveryListResponse(items, items.size()));
    }

    @PostMapping("/internal/sca/webhooks/dispatch")
    public ResponseEntity<DeliveryResponse> dispatchEvent(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @RequestBody DispatchPayload request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Webhook dispatch payload is required");
        }
        WebhookDelivery delivery = manageWebhooksUseCase.dispatchEvent(
                request.subscriptionId(),
                request.ceId(),
                request.ceType(),
                request.mandateId(),
                traceparent,
                request.payloadJson()
        );
        HttpStatus status = delivery.status() == WebhookDeliveryStatus.DELIVERED
                ? HttpStatus.CREATED
                : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(DeliveryResponse.from(delivery));
    }

    @PostMapping("/internal/sca/webhooks/deliveries/{deliveryId}/retry")
    public ResponseEntity<DeliveryResponse> retryDelivery(
            @PathVariable String deliveryId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        WebhookDelivery updated = manageWebhooksUseCase.retryDelivery(deliveryId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(DeliveryResponse.from(updated));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleConsentNotFound(ConsentNotFoundException ex) {
        return new ErrorResponse("CONSENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(WebhookNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleWebhookNotFound(WebhookNotFoundException ex) {
        return new ErrorResponse("WEBHOOK_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConsentState(ConsentStateException ex) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(WebhookStateConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleStateConflict(WebhookStateConflictException ex) {
        return new ErrorResponse("WEBHOOK_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(WebhookIdempotencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleIdempotencyConflict(WebhookIdempotencyConflictException ex) {
        return new ErrorResponse("IDEMPOTENCY_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InvalidConsentScopeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleInsufficientScope(InvalidConsentScopeException ex) {
        return new ErrorResponse("CONSENT_SCOPE_INSUFFICIENT", ex.getMessage());
    }

    @ExceptionHandler(WebhookLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(WebhookLimitExceededException ex) {
        return new ErrorResponse("WEBHOOK_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(WebhookFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleFeatureDisabled(WebhookFeatureDisabledException ex) {
        return new ErrorResponse("WEBHOOK_FEATURE_DISABLED", ex.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(Exception ex) {
        return new ErrorResponse("INVALID_WEBHOOK_REQUEST", ex.getMessage());
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record SubscriptionPayload(
            String callbackUrl,
            List<String> eventTypes,
            String signingKeyAlias
    ) {
    }

    public record DispatchPayload(
            String subscriptionId,
            String ceId,
            String ceType,
            String mandateId,
            String payloadJson
    ) {
    }

    public record SubscriptionResponse(
            String subscriptionId,
            String consentId,
            String idempotencyKey,
            String callbackUrl,
            List<String> eventTypes,
            String signingKeyAlias,
            String status,
            Instant createdAt
    ) {
        static SubscriptionResponse from(WebhookSubscription s) {
            return new SubscriptionResponse(
                    s.subscriptionId(),
                    s.consentId(),
                    s.idempotencyKey(),
                    s.callbackUrl(),
                    s.eventTypes(),
                    s.signingKeyAlias(),
                    s.status(),
                    s.createdAt()
            );
        }
    }

    public record SubscriptionListResponse(List<SubscriptionResponse> items, int count) {
    }

    public record DeliveryResponse(
            String deliveryId,
            String subscriptionId,
            String consentId,
            String ceId,
            String ceType,
            String traceparent,
            String mandateId,
            String hmacSignature,
            String status,
            int attemptCount,
            int lastHttpStatus,
            String lastError,
            Instant nextRetryAt,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        static DeliveryResponse from(WebhookDelivery d) {
            return new DeliveryResponse(
                    d.deliveryId(),
                    d.subscriptionId(),
                    d.consentId(),
                    d.ceId(),
                    d.ceType(),
                    d.traceparent(),
                    d.mandateId(),
                    d.hmacSignature(),
                    d.status().name(),
                    d.attemptCount(),
                    d.lastHttpStatus(),
                    d.lastError(),
                    d.nextRetryAt(),
                    d.version(),
                    d.createdAt(),
                    d.updatedAt()
            );
        }
    }

    public record DeliveryListResponse(List<DeliveryResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
