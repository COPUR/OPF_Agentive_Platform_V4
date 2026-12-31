package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.MonitorAmlFraudRiskUseCase;
import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import com.xbank.opf.party.domain.model.AmlFraudMonitoringException;
import com.xbank.opf.party.domain.model.AmlFraudResponseAction;
import com.xbank.opf.party.domain.model.PaymentRiskEvaluationCommand;
import com.xbank.opf.party.domain.model.TppRiskIndicators;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-73: Real-time AML and fraud risk indicator evaluation, step-up/compliance review response,
 * and SHA-256 hash-chained audit trail endpoints.
 */
@RestController
public class AmlFraudMonitoringController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String HOT_PATH_IO_HEADER = "X-Hot-Path-Io-Ops";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";

    private final MonitorAmlFraudRiskUseCase useCase;

    public AmlFraudMonitoringController(MonitorAmlFraudRiskUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/open-banking/v3.1/pisp/risk-assessments")
    public ResponseEntity<AmlFraudAssessmentDecision> evaluatePaymentRisk(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) PaymentRiskAssessmentRequest request,
            Authentication authentication
    ) {
        if (request == null || request.riskIndicators() == null) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RISK_INDICATORS",
                    "Request body with riskIndicators is required"
            );
        }
        RiskIndicatorsPayload ind = request.riskIndicators();
        TppRiskIndicators indicators = new TppRiskIndicators(
                ind.deviceFingerprint(),
                ind.psuIpAddress(),
                ind.geoLocationCountry(),
                ind.channel(),
                ind.tppRiskScore() == null ? -1 : ind.tppRiskScore(),
                Boolean.TRUE.equals(ind.velocityAnomaly()),
                Boolean.TRUE.equals(ind.newBeneficiary()),
                Boolean.TRUE.equals(ind.highRiskJurisdiction()),
                Boolean.TRUE.equals(ind.accountTakeoverSuspected()),
                Boolean.TRUE.equals(ind.sanctionsWatchlistHit()),
                ind.customerSessionAgeSeconds() == null ? -1 : ind.customerSessionAgeSeconds()
        );
        String resolvedInteraction = (interactionId == null || interactionId.isBlank())
                ? UUID.randomUUID().toString()
                : interactionId.trim();
        String tppId = extractPrincipalClientId(authentication, "tpp-unknown");

        AmlFraudAssessmentDecision decision = useCase.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                request.paymentId(),
                request.consentId(),
                idempotencyKey,
                tppId,
                request.creditorAccount(),
                request.amount(),
                request.currency(),
                indicators,
                resolvedInteraction
        ));
        HttpStatus status = decision.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(HOT_PATH_IO_HEADER, String.valueOf(decision.hotPathIoOps()))
                .header(AUDIT_HASH_HEADER, decision.auditHash())
                .body(decision);
    }

    @PostMapping("/internal/sca/aml-fraud/assessments/{assessmentId}/respond")
    public ResponseEntity<AmlFraudAssessmentDecision> respondToHeldAssessment(
            @PathVariable String assessmentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ComplianceResponseRequest request,
            Authentication authentication
    ) {
        if (request == null) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "Request body is required");
        }
        AmlFraudResponseAction action = parseResponseAction(request.action());
        String actor = extractPrincipalClientId(authentication, "internal-operator");
        AmlFraudAssessmentDecision updated = useCase.respondToHeldAssessment(
                assessmentId, idempotencyKey, action, actor, request.reason()
        );
        return ResponseEntity.ok()
                .header(AUDIT_HASH_HEADER, updated.auditHash())
                .body(updated);
    }

    @GetMapping({
            "/internal/sca/aml-fraud/assessments/{assessmentId}/audit-trail",
            "/portal/aml-fraud/audit-trail/{assessmentId}"
    })
    public ResponseEntity<AmlFraudAuditTrailResponse> getAuditTrail(@PathVariable String assessmentId) {
        List<AmlFraudAuditEvent> entries = useCase.getAuditTrail(assessmentId);
        boolean verified = useCase.verifyAuditChainIntegrity();
        String headHash = entries.isEmpty()
                ? AmlFraudAuditEvent.GENESIS_HASH
                : entries.get(entries.size() - 1).entryHash();
        return ResponseEntity.ok()
                .header(AUDIT_HASH_HEADER, headHash)
                .body(new AmlFraudAuditTrailResponse(assessmentId, verified, entries.size(), entries));
    }

    @ExceptionHandler(AmlFraudMonitoringException.class)
    public ResponseEntity<ErrorResponse> handleAmlException(AmlFraudMonitoringException ex) {
        return ResponseEntity.status(ex.httpStatus())
                .body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private static AmlFraudResponseAction parseResponseAction(String raw) {
        if (raw == null || raw.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RESPONSE_REQUEST", "action is required");
        }
        try {
            return AmlFraudResponseAction.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_RESPONSE_REQUEST",
                    "Unsupported response action: " + raw
            );
        }
    }

    private static String extractPrincipalClientId(Authentication authentication, String fallback) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth && authentication.isAuthenticated()) {
            Jwt jwt = jwtAuth.getToken();
            String azp = jwt.getClaimAsString("azp");
            if (azp != null && !azp.isBlank()) {
                return azp.trim();
            }
            if (jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
                return jwt.getSubject().trim();
            }
        }
        return fallback;
    }

    public record PaymentRiskAssessmentRequest(
            String paymentId,
            String consentId,
            String creditorAccount,
            BigDecimal amount,
            String currency,
            RiskIndicatorsPayload riskIndicators
    ) {
    }

    public record RiskIndicatorsPayload(
            String deviceFingerprint,
            String psuIpAddress,
            String geoLocationCountry,
            String channel,
            Integer tppRiskScore,
            Boolean velocityAnomaly,
            Boolean newBeneficiary,
            Boolean highRiskJurisdiction,
            Boolean accountTakeoverSuspected,
            Boolean sanctionsWatchlistHit,
            Integer customerSessionAgeSeconds
    ) {
    }

    public record ComplianceResponseRequest(String action, String reason) {
    }

    public record AmlFraudAuditTrailResponse(
            String assessmentId,
            boolean chainVerified,
            int count,
            List<AmlFraudAuditEvent> entries
    ) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
