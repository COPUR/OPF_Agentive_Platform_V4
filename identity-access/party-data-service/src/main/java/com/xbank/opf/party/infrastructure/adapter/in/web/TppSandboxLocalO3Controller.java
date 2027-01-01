package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageTppSandboxLocalO3UseCase;
import com.xbank.opf.party.domain.model.TppLocalO3Artifacts;
import com.xbank.opf.party.domain.model.TppLocalO3AuditRecord;
import com.xbank.opf.party.domain.model.TppLocalO3Exception;
import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.model.TppLocalO3TemplateDescriptor;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationCommand;
import com.xbank.opf.party.domain.model.TppLocalO3VerificationResult;
import com.xbank.opf.party.domain.model.TppO3ExecutionMode;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RBAC-protected Developer Sandbox REST adapter providing Nebras TPP local O3 cryptographic functions
 * (Prepare Encrypted PII, Prepare PAR Request Object JWT, Prepare Client Assertion) replacing hosted O3 Utilities (OPF-142).
 */
@RestController
@RequestMapping("/portal/sandbox/tpp/o3-local")
public class TppSandboxLocalO3Controller {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";

    private final ManageTppSandboxLocalO3UseCase useCase;

    public TppSandboxLocalO3Controller(ManageTppSandboxLocalO3UseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/templates")
    public ResponseEntity<LocalO3TemplatesResponse> getTemplates(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, useCase.currentAuditHeadHash())
                .body(new LocalO3TemplatesResponse(
                        useCase.policy().executionMode(),
                        useCase.policy().rejectHostedO3Utils(),
                        useCase.policy().defaultIssuer(),
                        useCase.policy().supportedSpecReleases(),
                        useCase.policy().maxJwtTtlSeconds(),
                        useCase.describeLocalPostmanTemplates()
                ));
    }

    @PostMapping("/prepare")
    public ResponseEntity<TppLocalO3Artifacts> prepareBundle(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) PrepareLocalO3Payload payload,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String actor = resolveActor(authentication);
        TppLocalO3Artifacts result = useCase.prepareLocalO3Bundle(new TppLocalO3PrepareCommand(
                idempotencyKey,
                payload == null ? null : payload.specRelease(),
                payload == null ? null : payload.clientId(),
                payload == null ? null : payload.issuer(),
                payload == null ? null : payload.signingKid(),
                payload == null ? null : payload.lfiEncryptionKid(),
                payload == null ? null : payload.redirectUri(),
                payload == null ? null : payload.scope(),
                payload == null ? null : payload.responseType(),
                payload == null ? null : payload.consentId(),
                payload == null ? null : payload.creditorIban(),
                payload == null ? null : payload.userName(),
                payload == null ? null : payload.tradingName(),
                payload == null ? null : payload.creditorName(),
                payload == null ? null : payload.paymentContextCode(),
                payload == null ? null : payload.pkceCodeVerifier(),
                payload == null ? null : payload.state(),
                payload == null ? null : payload.nonce(),
                payload == null ? 0 : payload.ttlSeconds(),
                payload != null && payload.useHostedO3Utils(),
                payload == null ? null : payload.hostedO3EndpointOverride(),
                actor,
                resolvedInteraction
        ));
        HttpStatus status = result.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(REPLAY_HEADER, Boolean.toString(result.idempotentReplay()))
                .header(AUDIT_HASH_HEADER, result.auditHash())
                .body(result);
    }

    @PostMapping("/verify")
    public ResponseEntity<TppLocalO3VerificationResult> verifyBundle(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) VerifyLocalO3Payload payload,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String actor = resolveActor(authentication);
        TppLocalO3VerificationResult result = useCase.verifyLocalO3Bundle(new TppLocalO3VerificationCommand(
                payload == null ? null : payload.expectedClientId(),
                payload == null ? null : payload.expectedIssuer(),
                payload == null ? null : payload.expectedCreditorIban(),
                payload == null ? null : payload.expectedUserName(),
                payload == null ? null : payload.expectedTradingName(),
                payload == null ? null : payload.encryptedPiiJwe(),
                payload == null ? null : payload.parRequestObjectJwt(),
                payload == null ? null : payload.clientAssertionJwt(),
                actor,
                resolvedInteraction
        ));
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, result.auditHash())
                .body(result);
    }

    @GetMapping("/preparations")
    public ResponseEntity<LocalO3PreparationListResponse> listPreparations(
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<TppLocalO3Artifacts> items = useCase.listPreparations(limit);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, useCase.currentAuditHeadHash())
                .body(new LocalO3PreparationListResponse(
                        useCase.policy().executionMode(),
                        items.size(),
                        items
                ));
    }

    @GetMapping("/audit-trail")
    public ResponseEntity<LocalO3AuditTrailResponse> getAuditTrail(
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<TppLocalO3AuditRecord> entries = useCase.getAuditTrail(limit);
        boolean verified = useCase.verifyAuditIntegrity();
        String headHash = useCase.currentAuditHeadHash();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, headHash)
                .body(new LocalO3AuditTrailResponse(
                        useCase.policy().executionMode(),
                        verified,
                        entries.size(),
                        headHash,
                        Instant.now(),
                        entries
                ));
    }

    @ExceptionHandler(TppLocalO3Exception.class)
    public ResponseEntity<LocalO3ErrorResponse> handleLocalO3Exception(TppLocalO3Exception ex) {
        return ResponseEntity.status(ex.httpStatus())
                .header(AUDIT_HASH_HEADER, ex.auditHash())
                .body(new LocalO3ErrorResponse(
                        ex.errorCode(),
                        ex.getMessage(),
                        ex.auditId(),
                        ex.auditSequence(),
                        ex.auditHash()
                ));
    }

    private static String resolveActor(Authentication authentication) {
        return authentication == null || authentication.getName() == null || authentication.getName().isBlank()
                ? "tpp-sandbox-caller"
                : authentication.getName().trim();
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record PrepareLocalO3Payload(
            String specRelease,
            String clientId,
            String issuer,
            String signingKid,
            String lfiEncryptionKid,
            String redirectUri,
            String scope,
            String responseType,
            String consentId,
            String creditorIban,
            String userName,
            String tradingName,
            String creditorName,
            String paymentContextCode,
            String pkceCodeVerifier,
            String state,
            String nonce,
            int ttlSeconds,
            boolean useHostedO3Utils,
            String hostedO3EndpointOverride
    ) {
    }

    public record VerifyLocalO3Payload(
            String expectedClientId,
            String expectedIssuer,
            String expectedCreditorIban,
            String expectedUserName,
            String expectedTradingName,
            String encryptedPiiJwe,
            String parRequestObjectJwt,
            String clientAssertionJwt
    ) {
    }

    public record LocalO3TemplatesResponse(
            TppO3ExecutionMode executionMode,
            boolean hostedO3UtilitiesDeprecated,
            String defaultIssuer,
            Set<String> supportedSpecReleases,
            int maxJwtTtlSeconds,
            List<TppLocalO3TemplateDescriptor> steps
    ) {
    }

    public record LocalO3PreparationListResponse(
            TppO3ExecutionMode executionMode,
            int count,
            List<TppLocalO3Artifacts> items
    ) {
    }

    public record LocalO3AuditTrailResponse(
            TppO3ExecutionMode executionMode,
            boolean chainVerified,
            int count,
            String headHash,
            Instant queriedAt,
            List<TppLocalO3AuditRecord> entries
    ) {
    }

    public record LocalO3ErrorResponse(
            String code,
            String message,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
    }
}
