package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageApiUsageMeteringUseCase;
import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.ApiUsageMeteringException;
import com.xbank.opf.party.domain.model.MeteringCallOutcome;
import com.xbank.opf.party.domain.model.MeteringIngestionReceipt;
import com.xbank.opf.party.domain.model.TppUsageBillingReport;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-74: UAE Open Finance v2.1 API usage metering ingestion and RBAC-protected TPP billing report endpoints.
 */
@RestController
public class ApiUsageMeteringController {

    private static final String HOT_PATH_QUERIES_HEADER = "X-Hot-Path-Queries";

    private final ManageApiUsageMeteringUseCase useCase;

    public ApiUsageMeteringController(ManageApiUsageMeteringUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/internal/sca/metering/calls")
    public ResponseEntity<MeteringIngestionReceipt> recordCompletedCall(
            @RequestBody(required = false) MeterCallRequest request
    ) {
        if (request == null) {
            throw ApiUsageMeteringException.badRequest("INVALID_METERING_EVENT", "Request body is required");
        }
        int statusCode = request.statusCode() == null ? 0 : request.statusCode();
        long latencyMs = request.latencyMs() == null ? -1L : request.latencyMs();
        MeteringCallOutcome outcome = resolveOutcome(request.outcome(), statusCode);

        ApiCallUsageEvent event = new ApiCallUsageEvent(
                request.eventId(),
                request.tppId(),
                request.endpoint(),
                request.billingPeriod(),
                outcome,
                statusCode,
                latencyMs,
                Instant.now()
        );
        MeteringIngestionReceipt receipt = useCase.recordCompletedCall(event);
        HttpStatus status = receipt.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status)
                .header(HOT_PATH_QUERIES_HEADER, String.valueOf(receipt.hotPathQueryCount()))
                .body(receipt);
    }

    @GetMapping({"/portal/metering/reports", "/internal/sca/metering/reports"})
    public ResponseEntity<TppUsageBillingReport> getBillingReport(
            @RequestParam(required = false) String billingPeriod,
            @RequestParam(required = false) String tppId
    ) {
        TppUsageBillingReport report = useCase.generateBillingReport(billingPeriod, Optional.ofNullable(tppId));
        return ResponseEntity.ok(report);
    }

    @ExceptionHandler(ApiUsageMeteringException.class)
    public ResponseEntity<ErrorResponse> handleMeteringException(ApiUsageMeteringException ex) {
        return ResponseEntity.status(ex.httpStatus())
                .body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private static MeteringCallOutcome resolveOutcome(String rawOutcome, int statusCode) {
        if (rawOutcome != null && !rawOutcome.isBlank()) {
            try {
                return MeteringCallOutcome.valueOf(rawOutcome.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw ApiUsageMeteringException.badRequest(
                        "INVALID_METERING_EVENT",
                        "Unsupported metering outcome: " + rawOutcome
                );
            }
        }
        return MeteringCallOutcome.fromStatusCode(statusCode);
    }

    public record MeterCallRequest(
            String eventId,
            String tppId,
            String endpoint,
            String billingPeriod,
            String outcome,
            Integer statusCode,
            Long latencyMs
    ) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
