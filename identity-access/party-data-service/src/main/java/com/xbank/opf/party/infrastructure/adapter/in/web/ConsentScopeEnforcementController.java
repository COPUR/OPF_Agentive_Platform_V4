package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeRecoveryUnavailableException;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.DownstreamRecoveryStatus;
import com.xbank.opf.party.domain.model.RecoveryCircuitState;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fail-closed Open Finance consent scope enforcement, optimistic CAS concurrency control,
 * atomic revocation, and tamper-evident audit trail controller (OPF-134, OPF-139).
 */
@RestController
@RequestMapping("/open-banking/v3.1/aisp/consents")
public class ConsentScopeEnforcementController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";

    private final EnforceConsentScopeUseCase enforceConsentScopeUseCase;

    public ConsentScopeEnforcementController(EnforceConsentScopeUseCase enforceConsentScopeUseCase) {
        this.enforceConsentScopeUseCase = enforceConsentScopeUseCase;
    }

    @GetMapping("/{consentId}/accounts/{accountId}/balances")
    public ResponseEntity<Map<String, Object>> getEnforcedBalances(
            @PathVariable String consentId,
            @PathVariable String accountId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        Long expectedVersion = parseIfMatchVersion(ifMatch);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        EnforceConsentScopeUseCase.EnforcedBalanceResult result = enforceConsentScopeUseCase.enforceAndReadBalances(
                consentId,
                accountId,
                tokenContext,
                resolvedInteraction,
                expectedVersion
        );
        List<Map<String, Object>> balances = result.balances().stream()
                .map(ConsentScopeEnforcementController::toBalanceDto)
                .toList();
        ConsentScopeAuditEntry audit = result.auditEntry();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, audit.entryHash())
                .header(HttpHeaders.ETAG, formatEtag(result.consentVersion()))
                .body(Map.of(
                        "Data", Map.of("Balance", balances),
                        "Links", Map.of("Self", "/open-banking/v3.1/aisp/consents/" + consentId + "/accounts/" + accountId + "/balances"),
                        "Meta", Map.of(
                                "TotalPages", 1,
                                "ConsentVersion", result.consentVersion(),
                                "AuditId", audit.auditId(),
                                "AuditSequence", audit.sequence(),
                                "AuditHash", audit.entryHash()
                        )
                ));
    }

    @PostMapping("/{consentId}/enforce")
    public ResponseEntity<EnforcementResponse> enforceScope(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody(required = false) ScopeEnforcementRequest request,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        Long headerVersion = parseIfMatchVersion(ifMatch);
        Long expectedVersion = headerVersion != null
                ? headerVersion
                : (request == null ? null : request.expectedVersion());
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        String requestedScope = request == null ? null : request.requestedScope();
        EnforceConsentScopeUseCase.EnforcedScopeResult result = enforceConsentScopeUseCase.enforceScope(
                consentId,
                requestedScope,
                tokenContext,
                resolvedInteraction,
                expectedVersion
        );
        ConsentScopeAuditEntry audit = result.auditEntry();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, audit.entryHash())
                .header(HttpHeaders.ETAG, formatEtag(result.consentVersion()))
                .body(new EnforcementResponse(
                        result.decision().outcome().name(),
                        result.decision().reasonCode(),
                        result.decision().consentId(),
                        result.decision().requestedScope(),
                        result.decision().grantedScope(),
                        result.consentVersion(),
                        audit.auditId(),
                        audit.sequence(),
                        audit.entryHash()
                ));
    }

    @PostMapping("/{consentId}/revoke")
    public ResponseEntity<RevocationResponse> revokeConsent(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        Long expectedVersion = parseIfMatchVersion(ifMatch);
        ConsentTokenContext tokenContext = extractTokenContext(authentication);
        EnforceConsentScopeUseCase.RevocationResult result = enforceConsentScopeUseCase.revokeConsent(
                consentId,
                expectedVersion,
                tokenContext,
                resolvedInteraction
        );
        ConsentScopeAuditEntry audit = result.auditEntry();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, audit.entryHash())
                .header(HttpHeaders.ETAG, formatEtag(result.consentVersion()))
                .body(new RevocationResponse(
                        result.consentId(),
                        result.status().name(),
                        result.consentVersion(),
                        audit.auditId(),
                        audit.sequence(),
                        audit.entryHash()
                ));
    }

    @GetMapping("/{consentId}/audit-trail")
    public ResponseEntity<AuditTrailResponse> getAuditTrail(
            @PathVariable String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<ConsentScopeAuditEntry> entries = enforceConsentScopeUseCase.getAuditTrail(consentId);
        boolean chainVerified = enforceConsentScopeUseCase.verifyAuditIntegrity();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .body(new AuditTrailResponse(consentId, chainVerified, entries.size(), entries));
    }

    @GetMapping("/recovery-status")
    public ResponseEntity<RecoveryStatusResponse> getRecoveryStatus(
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<DownstreamRecoveryStatus> dependencies = enforceConsentScopeUseCase.getAllRecoveryStatuses();
        boolean allClosed = dependencies.stream()
                .allMatch(dep -> dep.circuitState() == RecoveryCircuitState.CLOSED);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .body(new RecoveryStatusResponse(allClosed, dependencies));
    }

    @ExceptionHandler(ConsentScopeRecoveryUnavailableException.class)
    public ResponseEntity<RecoveryUnavailableErrorResponse> handleRecoveryUnavailable(
            ConsentScopeRecoveryUnavailableException ex
    ) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(new RecoveryUnavailableErrorResponse(
                        ex.reasonCode(),
                        ex.getMessage(),
                        ex.dependencyName(),
                        ex.attemptsExecuted(),
                        ex.circuitState().name(),
                        ex.retryAfterSeconds(),
                        ex.auditId(),
                        ex.entryHash()
                ));
    }

    @ExceptionHandler(ConsentScopeConcurrencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ConcurrencyConflictErrorResponse handleConcurrencyConflict(ConsentScopeConcurrencyConflictException ex) {
        return new ConcurrencyConflictErrorResponse(
                ex.reasonCode(),
                ex.getMessage(),
                ex.auditId(),
                ex.entryHash(),
                ex.expectedVersion(),
                ex.actualVersion()
        );
    }

    @ExceptionHandler(ConsentScopeEnforcementException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public EnforcementErrorResponse handleEnforcementDenied(ConsentScopeEnforcementException ex) {
        return new EnforcementErrorResponse(ex.reasonCode(), ex.getMessage(), ex.auditId(), ex.entryHash());
    }

    @ExceptionHandler(AispAccountNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public EnforcementErrorResponse handleAccountNotFound(AispAccountNotFoundException ex) {
        return new EnforcementErrorResponse("ACCOUNT_NOT_FOUND", ex.getMessage(), "", "");
    }

    private static Long parseIfMatchVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return null;
        }
        String candidate = ifMatch.trim();
        if (candidate.startsWith("W/") || candidate.startsWith("w/")) {
            candidate = candidate.substring(2).trim();
        }
        if (candidate.startsWith("\"") && candidate.endsWith("\"") && candidate.length() >= 2) {
            candidate = candidate.substring(1, candidate.length() - 1).trim();
        }
        try {
            long version = Long.parseLong(candidate);
            if (version < 0L) {
                throw new ConsentScopeEnforcementException(
                        "INVALID_VERSION_HEADER", "If-Match version must be non-negative", "", "");
            }
            return version;
        } catch (NumberFormatException ex) {
            throw new ConsentScopeEnforcementException(
                    "INVALID_VERSION_HEADER", "Malformed If-Match consent version header", "", "");
        }
    }

    private static String formatEtag(long version) {
        return "\"" + version + "\"";
    }

    private static ConsentTokenContext extractTokenContext(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth) || !authentication.isAuthenticated()) {
            return ConsentTokenContext.unauthenticated();
        }
        Jwt jwt = jwtAuth.getToken();
        String clientId = firstNonBlank(jwt.getClaimAsString("client_id"), jwt.getClaimAsString("azp"), jwt.getSubject());
        Set<String> scopes = extractScopes(jwt, jwtAuth.getAuthorities());
        String boundConsentId = jwt.getClaimAsString("consent_id");
        boolean clientBound = isClientBound(jwt);
        return ConsentTokenContext.authenticated(clientId, scopes, boundConsentId, jwt.getExpiresAt(), clientBound);
    }

    private static Set<String> extractScopes(Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
        Set<String> scopes = new LinkedHashSet<>();
        Object scopeClaim = jwt.getClaim("scope");
        if (scopeClaim instanceof String scopeText && !scopeText.isBlank()) {
            for (String token : scopeText.trim().split("[,\\s]+")) {
                if (!token.isBlank()) {
                    scopes.add(token.trim());
                }
            }
        } else if (scopeClaim instanceof Collection<?> values) {
            for (Object v : values) {
                if (v != null && !v.toString().isBlank()) {
                    scopes.add(v.toString().trim());
                }
            }
        }
        for (GrantedAuthority authority : authorities) {
            String name = authority.getAuthority();
            if (name != null && name.startsWith("SCOPE_")) {
                scopes.add(name.substring("SCOPE_".length()));
            }
        }
        return scopes;
    }

    private static boolean isClientBound(Jwt jwt) {
        Object cnf = jwt.getClaim("cnf");
        if (cnf instanceof Map<?, ?> cnfMap) {
            Object x5t = cnfMap.get("x5t#S256");
            Object jkt = cnfMap.get("jkt");
            if ((x5t != null && !x5t.toString().isBlank()) || (jkt != null && !jkt.toString().isBlank())) {
                return true;
            }
        }
        String binding = jwt.getClaimAsString("opf_client_binding");
        return "MTLS".equalsIgnoreCase(binding)
                || "DPOP".equalsIgnoreCase(binding)
                || "PRIVATE_KEY_JWT".equalsIgnoreCase(binding);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private static Map<String, Object> toBalanceDto(AispBalance balance) {
        return Map.of(
                "AccountId", balance.accountId(),
                "Type", balance.balanceType(),
                "CreditDebitIndicator", balance.creditDebitIndicator(),
                "DateTime", balance.dateTime().toString(),
                "Amount", Map.of(
                        "Amount", balance.amount(),
                        "Currency", balance.currency()
                )
        );
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record ScopeEnforcementRequest(String requestedScope, Long expectedVersion) {
    }

    public record EnforcementResponse(
            String outcome,
            String reasonCode,
            String consentId,
            String requestedScope,
            String grantedScope,
            long consentVersion,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
    }

    public record RevocationResponse(
            String consentId,
            String status,
            long consentVersion,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
    }

    public record AuditTrailResponse(
            String consentId,
            boolean chainVerified,
            int count,
            List<ConsentScopeAuditEntry> entries
    ) {
    }

    public record EnforcementErrorResponse(String code, String message, String auditId, String auditHash) {
    }

    public record ConcurrencyConflictErrorResponse(
            String code,
            String message,
            String auditId,
            String auditHash,
            long expectedVersion,
            long actualVersion
    ) {
    }

    public record RecoveryUnavailableErrorResponse(
            String code,
            String message,
            String dependency,
            int attemptsExecuted,
            String circuitState,
            long retryAfterSeconds,
            String auditId,
            String auditHash
    ) {
    }

    public record RecoveryStatusResponse(
            boolean allClosed,
            List<DownstreamRecoveryStatus> dependencies
    ) {
    }
}
