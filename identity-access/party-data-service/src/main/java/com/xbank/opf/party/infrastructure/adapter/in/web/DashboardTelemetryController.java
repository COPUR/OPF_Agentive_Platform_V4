package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.QueryDashboardTelemetryUseCase;
import com.xbank.opf.party.domain.model.DashboardTelemetryDisabledException;
import com.xbank.opf.party.domain.model.DashboardTelemetryLimitExceededException;
import com.xbank.opf.party.domain.model.DashboardTelemetrySummary;
import com.xbank.opf.party.domain.model.DashboardTelemetryValidationException;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-36 (OF-DASH-UI / P1-23): Open Finance operational KPIs, API conformance status,
 * TPP onboarding funnel, and CI Test Health endpoints.
 */
@RestController
public class DashboardTelemetryController {

    private final QueryDashboardTelemetryUseCase useCase;

    public DashboardTelemetryController(QueryDashboardTelemetryUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/portal/sandbox/dashboard/summary")
    public ResponseEntity<DashboardTelemetrySummary> summary() {
        return ResponseEntity.ok(useCase.getDashboardSummary());
    }

    @GetMapping("/portal/sandbox/test-health")
    public ResponseEntity<DashboardTestHealthSnapshot> testHealth() {
        return ResponseEntity.ok(useCase.getTestHealth());
    }

    @PostMapping("/internal/sca/dashboard/test-health")
    public ResponseEntity<DashboardTestHealthSnapshot> publishTestHealth(
            @RequestBody(required = false) TestHealthPublishRequest request
    ) {
        if (request == null) {
            throw new DashboardTelemetryValidationException("Request body is required");
        }
        DashboardTestHealthSnapshot snapshot = new DashboardTestHealthSnapshot(
                request.lastCiResult(),
                request.measuredCoveragePct(),
                request.unitTestsCount(),
                request.integrationTestsCount(),
                request.regressionTestsCount(),
                request.flakyTests() == null ? List.of() : request.flakyTests(),
                request.manifest(),
                Instant.now()
        );
        return ResponseEntity.ok(useCase.recordTestHealth(snapshot));
    }

    @ExceptionHandler(DashboardTelemetryValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(DashboardTelemetryValidationException ex) {
        return new ErrorResponse("INVALID_DASHBOARD_REQUEST", ex.getMessage());
    }

    @ExceptionHandler(DashboardTelemetryLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(DashboardTelemetryLimitExceededException ex) {
        return new ErrorResponse("DASHBOARD_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(DashboardTelemetryDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleDisabled(DashboardTelemetryDisabledException ex) {
        return new ErrorResponse("DASHBOARD_TELEMETRY_DISABLED", ex.getMessage());
    }

    public record TestHealthPublishRequest(
            String lastCiResult,
            double measuredCoveragePct,
            int unitTestsCount,
            int integrationTestsCount,
            int regressionTestsCount,
            List<String> flakyTests,
            String manifest
    ) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
