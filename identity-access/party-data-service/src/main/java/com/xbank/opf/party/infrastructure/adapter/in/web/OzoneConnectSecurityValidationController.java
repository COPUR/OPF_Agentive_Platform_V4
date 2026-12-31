package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.EvaluateOzoneConnectNetworkPolicyUseCase;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDeniedException;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectEnvironment;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST adapter exposing Nebras Ozone Connect mandatory mTLS/IP-allowlisted connectivity probe
 * and RBAC-protected internal production Security Validation (pen-test tests 1-4) & SHA-256 audit trail (OPF-141).
 */
@RestController
public class OzoneConnectSecurityValidationController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";

    private final EvaluateOzoneConnectNetworkPolicyUseCase useCase;

    public OzoneConnectSecurityValidationController(EvaluateOzoneConnectNetworkPolicyUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/ozone-connect/v1/connectivity-check")
    public ResponseEntity<Map<String, Object>> connectivityCheck(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, useCase.currentAuditHeadHash())
                .body(Map.of(
                        "status", "CONNECTED",
                        "environment", useCase.policy().environment().name(),
                        "mtlsEnforced", true,
                        "ipAllowlistEnforced", useCase.policy().enabled()
                ));
    }

    @PostMapping("/internal/sca/ozone-connect/security-validation")
    public ResponseEntity<OzoneConnectSecurityValidationReport> runSecurityValidation(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) SecurityValidationPayload payload
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        OzoneConnectSecurityValidationRequest request = new OzoneConnectSecurityValidationRequest(
                idempotencyKey,
                payload == null ? null : payload.nonAllowlistedSourceIp(),
                payload == null ? null : payload.temporarilyAllowlistedTesterIp(),
                payload == null ? null : payload.apiHubCertSubject(),
                payload == null ? null : payload.trustFrameworkCertSubject(),
                resolvedInteraction
        );

        OzoneConnectSecurityValidationReport report = useCase.runSecurityValidation(request);
        HttpStatus status = report.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(REPLAY_HEADER, Boolean.toString(report.idempotentReplay()))
                .header(AUDIT_HASH_HEADER, report.headAuditHash())
                .body(report);
    }

    @GetMapping("/internal/sca/ozone-connect/audit-trail")
    public ResponseEntity<OzoneAuditTrailResponse> getAuditTrail(
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<OzoneConnectAllowlistAuditRecord> entries = useCase.getRecentAuditTrail(limit);
        boolean verified = useCase.verifyAuditIntegrity();
        String headHash = useCase.currentAuditHeadHash();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, headHash)
                .body(new OzoneAuditTrailResponse(
                        useCase.policy().environment(),
                        verified,
                        entries.size(),
                        headHash,
                        Instant.now(),
                        entries
                ));
    }

    @ExceptionHandler(OzoneConnectAccessDeniedException.class)
    public ResponseEntity<SecurityValidationErrorResponse> handleDenied(OzoneConnectAccessDeniedException ex) {
        return ResponseEntity.status(ex.httpStatus())
                .header(AUDIT_HASH_HEADER, ex.auditHash())
                .body(new SecurityValidationErrorResponse(
                        ex.reasonCode(),
                        ex.getMessage(),
                        ex.auditId(),
                        ex.auditSequence(),
                        ex.auditHash()
                ));
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record SecurityValidationPayload(
            String nonAllowlistedSourceIp,
            String temporarilyAllowlistedTesterIp,
            String apiHubCertSubject,
            String trustFrameworkCertSubject
    ) {
    }

    public record OzoneAuditTrailResponse(
            OzoneConnectEnvironment environment,
            boolean chainVerified,
            int count,
            String headHash,
            Instant queriedAt,
            List<OzoneConnectAllowlistAuditRecord> entries
    ) {
    }

    public record SecurityValidationErrorResponse(
            String code,
            String message,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
    }
}
