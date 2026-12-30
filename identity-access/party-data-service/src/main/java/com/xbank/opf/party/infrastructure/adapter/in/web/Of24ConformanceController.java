package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ExecuteConformanceReleaseUseCase;
import com.xbank.opf.party.domain.model.ConformanceConflictException;
import com.xbank.opf.party.domain.model.ConformanceFeatureDisabledException;
import com.xbank.opf.party.domain.model.ConformanceLimitExceededException;
import com.xbank.opf.party.domain.model.ConformanceRunRecord;
import com.xbank.opf.party.domain.model.ConformanceValidationException;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-31 (OF-24): Spec-driven Al Tareq conformance & buddy-testing execution
 * controller across releases R2, v2.1, and v2.2 under /portal/sandbox/conformance.
 */
@RestController
@RequestMapping("/portal/sandbox/conformance")
public class Of24ConformanceController {

    private final ExecuteConformanceReleaseUseCase useCase;

    public Of24ConformanceController(ExecuteConformanceReleaseUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/run")
    public ResponseEntity<ConformanceRunResponse> runReleaseConformance(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ConformanceRunRequest request
    ) {
        if (request == null) {
            throw new ConformanceValidationException("Request body is required");
        }
        ConformanceRunRecord record = useCase.executeReleaseConformance(
                idempotencyKey,
                request.specRelease(),
                request.mode(),
                request.tppOrganisationId()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(ConformanceRunResponse.from(record));
    }

    @GetMapping("/runs")
    public ResponseEntity<ConformanceRunListResponse> listRuns() {
        List<ConformanceRunResponse> items = useCase.listConformanceRuns().stream()
                .map(ConformanceRunResponse::from)
                .toList();
        return ResponseEntity.ok(new ConformanceRunListResponse(items, items.size()));
    }

    @ExceptionHandler(ConformanceValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleValidation(ConformanceValidationException ex) {
        return new ErrorResponse("INVALID_CONFORMANCE_REQUEST", ex.getMessage());
    }

    @ExceptionHandler(ConformanceConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConflict(ConformanceConflictException ex) {
        return new ErrorResponse("CONFORMANCE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(ConformanceLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimit(ConformanceLimitExceededException ex) {
        return new ErrorResponse("CONFORMANCE_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(ConformanceFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleDisabled(ConformanceFeatureDisabledException ex) {
        return new ErrorResponse("CONFORMANCE_FEATURE_DISABLED", ex.getMessage());
    }

    public record ConformanceRunRequest(String specRelease, String mode, String tppOrganisationId) {
    }

    public record ConformanceRunResponse(
            String runId,
            String specRelease,
            String mode,
            String tppOrganisationId,
            String status,
            int contractPathsVerified,
            List<String> verifiedJourneys,
            List<String> securityProfiles,
            Instant executedAt
    ) {
        static ConformanceRunResponse from(ConformanceRunRecord r) {
            return new ConformanceRunResponse(
                    r.runId(),
                    r.specRelease(),
                    r.mode(),
                    r.tppOrganisationId(),
                    r.status(),
                    r.contractPathsVerified(),
                    r.verifiedJourneys(),
                    r.securityProfiles(),
                    r.executedAt()
            );
        }
    }

    public record ConformanceRunListResponse(List<ConformanceRunResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
