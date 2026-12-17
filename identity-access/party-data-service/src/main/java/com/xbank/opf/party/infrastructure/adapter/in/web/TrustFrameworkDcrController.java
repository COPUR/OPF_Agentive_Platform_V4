package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageTrustFrameworkDcrUseCase;
import com.xbank.opf.party.domain.model.DynamicClientRegistration;
import com.xbank.opf.party.domain.model.TrustFrameworkConflictException;
import com.xbank.opf.party.domain.model.TrustFrameworkFeatureDisabledException;
import com.xbank.opf.party.domain.model.TrustFrameworkLimitExceededException;
import com.xbank.opf.party.domain.model.TrustFrameworkNotFoundException;
import com.xbank.opf.party.domain.model.TrustFrameworkOutboxEvent;
import com.xbank.opf.party.domain.model.TrustFrameworkParticipant;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.domain.model.TrustFrameworkRoleViolationException;
import com.xbank.opf.party.domain.model.TrustFrameworkValidationException;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-27 (OF-04): Al Tareq Trust Framework participant directory, SSA verification,
 * role-scoped Dynamic Client Registration (BDSP, BSIP, INSURANCE), and authorization checks.
 */
@RestController
public class TrustFrameworkDcrController {

    private final ManageTrustFrameworkDcrUseCase useCase;

    public TrustFrameworkDcrController(ManageTrustFrameworkDcrUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/internal/sca/trust-framework/participants")
    public ResponseEntity<ParticipantResponse> registerParticipant(
            @RequestBody(required = false) RegisterParticipantRequest request
    ) {
        if (request == null) {
            throw new TrustFrameworkValidationException("Request body is required");
        }
        Set<TrustFrameworkRole> roles = TrustFrameworkRole.parseRoles(request.roles());
        TrustFrameworkParticipant participant = useCase.registerParticipant(
                request.organisationName(),
                request.jurisdiction(),
                request.directoryId(),
                roles,
                request.jwksUri()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(ParticipantResponse.from(participant));
    }

    @PostMapping("/internal/sca/trust-framework/participants/{participantId}/revoke")
    public ResponseEntity<ParticipantResponse> revokeParticipant(
            @PathVariable("participantId") String participantId,
            @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        return ResponseEntity.ok(ParticipantResponse.from(useCase.revokeParticipant(participantId, traceparent)));
    }

    @GetMapping("/internal/sca/trust-framework/outbox")
    public ResponseEntity<OutboxListResponse> listOutboxEvents() {
        List<OutboxEventResponse> items = useCase.listOutboxEvents().stream()
                .map(OutboxEventResponse::from)
                .toList();
        return ResponseEntity.ok(new OutboxListResponse(items, items.size()));
    }

    @GetMapping("/souq/trust-framework/directory")
    public ResponseEntity<DirectoryListResponse> listDirectory() {
        List<ParticipantResponse> items = useCase.listDirectoryParticipants().stream()
                .map(ParticipantResponse::from)
                .toList();
        return ResponseEntity.ok(new DirectoryListResponse(items, items.size()));
    }

    @PostMapping("/souq/trust-framework/dcr/register")
    public ResponseEntity<DcrClientResponse> registerDynamicClient(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @RequestBody(required = false) DcrRegisterRequest request
    ) {
        if (request == null) {
            throw new TrustFrameworkValidationException("Request body is required");
        }
        Set<TrustFrameworkRole> requestedRoles = TrustFrameworkRole.parseRoles(request.requestedRoles());
        Set<String> requestedScopes = request.requestedScopes() == null ? Set.of() : Set.copyOf(request.requestedScopes());
        DynamicClientRegistration client = useCase.registerDynamicClient(
                idempotencyKey,
                request.softwareStatement(),
                request.clientName(),
                requestedRoles,
                requestedScopes,
                request.redirectUris() == null ? List.of() : request.redirectUris(),
                traceparent
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(DcrClientResponse.from(client));
    }

    @PostMapping("/souq/trust-framework/dcr/{clientId}/authorize-check")
    public ResponseEntity<AuthorizeCheckResponse> checkRoleAccess(
            @PathVariable("clientId") String clientId,
            @RequestBody(required = false) AuthorizeCheckRequest request
    ) {
        if (request == null) {
            throw new TrustFrameworkValidationException("Request body is required");
        }
        TrustFrameworkRole role = TrustFrameworkRole.parse(request.requiredRole());
        boolean authorized = useCase.verifyClientRoleAccess(clientId, role, request.requiredScope());
        return ResponseEntity.ok(new AuthorizeCheckResponse(clientId, role.name(), request.requiredScope(), authorized));
    }

    @ExceptionHandler(TrustFrameworkValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(TrustFrameworkValidationException ex) {
        return new ErrorResponse("INVALID_TRUST_FRAMEWORK_REQUEST", ex.getMessage());
    }

    @ExceptionHandler(TrustFrameworkRoleViolationException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleForbidden(TrustFrameworkRoleViolationException ex) {
        return new ErrorResponse("TRUST_FRAMEWORK_ROLE_FORBIDDEN", ex.getMessage());
    }

    @ExceptionHandler(TrustFrameworkNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleNotFound(TrustFrameworkNotFoundException ex) {
        return new ErrorResponse("TRUST_FRAMEWORK_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(TrustFrameworkConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConflict(TrustFrameworkConflictException ex) {
        return new ErrorResponse("TRUST_FRAMEWORK_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(TrustFrameworkLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(TrustFrameworkLimitExceededException ex) {
        return new ErrorResponse("TRUST_FRAMEWORK_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(TrustFrameworkFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleDisabled(TrustFrameworkFeatureDisabledException ex) {
        return new ErrorResponse("TRUST_FRAMEWORK_FEATURE_DISABLED", ex.getMessage());
    }

    public record RegisterParticipantRequest(
            String organisationName,
            String jurisdiction,
            String directoryId,
            List<String> roles,
            String jwksUri
    ) {
    }

    public record DcrRegisterRequest(
            String softwareStatement,
            String clientName,
            List<String> requestedRoles,
            List<String> requestedScopes,
            List<String> redirectUris
    ) {
    }

    public record AuthorizeCheckRequest(String requiredRole, String requiredScope) {
    }

    public record ParticipantResponse(
            String participantId,
            String organisationName,
            String jurisdiction,
            String directoryId,
            List<String> roles,
            String status,
            String jwksUri,
            Instant registeredAt,
            Instant updatedAt
    ) {
        static ParticipantResponse from(TrustFrameworkParticipant p) {
            return new ParticipantResponse(
                    p.participantId(),
                    p.organisationName(),
                    p.jurisdiction(),
                    p.directoryId(),
                    p.roles().stream().map(Enum::name).sorted().toList(),
                    p.status().name(),
                    p.jwksUri(),
                    p.registeredAt(),
                    p.updatedAt()
            );
        }
    }

    public record DirectoryListResponse(List<ParticipantResponse> items, int count) {
    }

    public record DcrClientResponse(
            String clientId,
            String participantId,
            String ssaId,
            String softwareId,
            String clientName,
            List<String> grantedRoles,
            Set<String> grantedScopes,
            List<String> redirectUris,
            String jwkThumbprint,
            String status,
            Instant createdAt
    ) {
        static DcrClientResponse from(DynamicClientRegistration c) {
            return new DcrClientResponse(
                    c.clientId(),
                    c.participantId(),
                    c.ssaId(),
                    c.softwareId(),
                    c.clientName(),
                    c.grantedRoles().stream().map(Enum::name).sorted().toList(),
                    c.grantedScopes(),
                    c.redirectUris(),
                    c.jwkThumbprint(),
                    c.status().name(),
                    c.createdAt()
            );
        }
    }

    public record AuthorizeCheckResponse(
            String clientId,
            String requiredRole,
            String requiredScope,
            boolean authorized
    ) {
    }

    public record OutboxEventResponse(
            String eventId,
            String ceId,
            String ceType,
            String traceparent,
            String participantId,
            String clientId,
            String payloadJson,
            Instant occurredAt
    ) {
        static OutboxEventResponse from(TrustFrameworkOutboxEvent e) {
            return new OutboxEventResponse(
                    e.eventId(),
                    e.ceId(),
                    e.ceType(),
                    e.traceparent(),
                    e.participantId(),
                    e.clientId(),
                    e.payloadJson(),
                    e.occurredAt()
            );
        }
    }

    public record OutboxListResponse(List<OutboxEventResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
