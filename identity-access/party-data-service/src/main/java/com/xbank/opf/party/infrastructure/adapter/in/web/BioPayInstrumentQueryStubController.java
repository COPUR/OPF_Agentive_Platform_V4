package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.QueryBioPayInstrumentUseCase;
import com.xbank.opf.party.domain.model.BioPayException;
import com.xbank.opf.party.domain.model.BioPayInstrumentQueryResult;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-69: Draft contract stub controller for UAE BioPay v2.2-alpha1 BPIP POST /instrument-query.
 * Zero biometric data is stored or logged.
 */
@RestController
public class BioPayInstrumentQueryStubController {

    private final QueryBioPayInstrumentUseCase useCase;

    public BioPayInstrumentQueryStubController(QueryBioPayInstrumentUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping({"/instrument-query", "/open-banking/v2.2-alpha1/biopay/instrument-query"})
    public ResponseEntity<BioPayInstrumentQueryResult> queryInstrument(
            Authentication authentication,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) BioPayInstrumentQueryRequest request
    ) {
        if (request == null) {
            throw new BioPayException("INVALID_BIOPAY_REQUEST", BioPayException.ErrorCategory.VALIDATION,
                    "Request body is required");
        }
        String clientId = extractClientId(authentication);
        Set<String> callerRoles = extractCallerRoles(authentication);
        BioPayInstrumentQueryResult result = useCase.queryInstrument(
                idempotencyKey,
                clientId,
                callerRoles,
                request.merchantId(),
                request.icpIdentityTokenJwe(),
                request.encryptedRequestJwe(),
                request.requestJwsSignature()
        );
        return ResponseEntity.ok(result);
    }

    @ExceptionHandler(BioPayException.class)
    public ResponseEntity<ErrorResponse> handleBioPayException(BioPayException ex) {
        HttpStatus status = switch (ex.category()) {
            case VALIDATION -> HttpStatus.BAD_REQUEST;
            case ROLE_FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT -> HttpStatus.CONFLICT;
            case LIMIT_EXCEEDED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case FEATURE_DISABLED -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private static String extractClientId(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            Jwt jwt = jwtAuth.getToken();
            String clientId = jwt.getClaimAsString("client_id");
            if (clientId != null && !clientId.isBlank()) {
                return clientId;
            }
            return jwt.getSubject();
        }
        return "";
    }

    private static Set<String> extractCallerRoles(Authentication authentication) {
        Set<String> roles = new LinkedHashSet<>();
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            Object rawRoles = jwtAuth.getToken().getClaim("roles");
            if (rawRoles instanceof Collection<?> collection) {
                collection.forEach(item -> {
                    if (item != null) {
                        roles.add(item.toString());
                    }
                });
            }
        }
        return roles;
    }

    public record BioPayInstrumentQueryRequest(
            String merchantId,
            String icpIdentityTokenJwe,
            String encryptedRequestJwe,
            String requestJwsSignature
    ) {}

    public record ErrorResponse(String code, String message) {}
}
