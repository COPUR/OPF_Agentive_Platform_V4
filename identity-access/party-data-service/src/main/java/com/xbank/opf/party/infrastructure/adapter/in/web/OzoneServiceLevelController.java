package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.MonitorOzoneServiceLevelsUseCase;
import com.xbank.opf.party.domain.model.OzoneSampleIngestionReceipt;
import com.xbank.opf.party.domain.model.OzoneSloEvaluationReport;
import com.xbank.opf.party.domain.model.OzoneSloException;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.OzoneTrafficSource;
import com.xbank.opf.party.domain.model.ReleaseRolloutControlRecord;
import com.xbank.opf.party.domain.model.RolloutStageState;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPF-75: UAE Open Finance v2.1 Ozone Connect service-level telemetry ingestion,
 * staged release rollout control, and RBAC-protected SLO evaluation endpoints.
 */
@RestController
public class OzoneServiceLevelController {

    private static final String HOT_PATH_QUERIES_HEADER = "X-Hot-Path-Queries";

    private final MonitorOzoneServiceLevelsUseCase useCase;

    public OzoneServiceLevelController(MonitorOzoneServiceLevelsUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/internal/sca/ozone-slo/samples")
    public ResponseEntity<OzoneSampleIngestionReceipt> recordSample(
            @RequestBody(required = false) RecordOzoneSampleRequest request
    ) {
        if (request == null) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "Request body is required");
        }
        OzoneTrafficSource source = parseTrafficSource(request.trafficSource());
        int statusCode = request.statusCode() == null ? 0 : request.statusCode();
        long responseTimeMs = request.responseTimeMs() == null ? -1L : request.responseTimeMs();
        boolean dqValid = request.dataQualityValid() == null || request.dataQualityValid();

        OzoneTrafficSample sample = new OzoneTrafficSample(
                request.sampleId(),
                request.endpoint(),
                source,
                statusCode,
                responseTimeMs,
                dqValid,
                request.releaseId(),
                Instant.now()
        );
        OzoneSampleIngestionReceipt receipt = useCase.recordTrafficSample(sample);
        HttpStatus status = receipt.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status)
                .header(HOT_PATH_QUERIES_HEADER, String.valueOf(receipt.hotPathQueryCount()))
                .body(receipt);
    }

    @PostMapping("/internal/sca/ozone-slo/releases/stage")
    public ResponseEntity<ReleaseRolloutControlRecord> transitionStage(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ReleaseStageTransitionRequest request
    ) {
        if (request == null) {
            throw OzoneSloException.badRequest("INVALID_ROLLOUT_TRANSITION", "Request body is required");
        }
        RolloutStageState targetStage = parseRolloutStage(request.targetStage());
        ReleaseRolloutControlRecord updated = useCase.transitionReleaseStage(
                idempotencyKey,
                request.releaseId(),
                targetStage
        );
        return ResponseEntity.ok(updated);
    }

    @GetMapping({"/portal/ozone-slo/report", "/internal/sca/ozone-slo/report"})
    public ResponseEntity<OzoneSloEvaluationReport> evaluateReport(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        return ResponseEntity.ok(useCase.evaluateServiceLevels(Optional.ofNullable(idempotencyKey)));
    }

    @ExceptionHandler(OzoneSloException.class)
    public ResponseEntity<ErrorResponse> handleSloException(OzoneSloException ex) {
        return ResponseEntity.status(ex.httpStatus())
                .body(new ErrorResponse(ex.errorCode(), ex.getMessage()));
    }

    private static OzoneTrafficSource parseTrafficSource(String raw) {
        if (raw == null || raw.isBlank()) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "trafficSource is required");
        }
        try {
            return OzoneTrafficSource.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "Unsupported trafficSource: " + raw);
        }
    }

    private static RolloutStageState parseRolloutStage(String raw) {
        if (raw == null || raw.isBlank()) {
            throw OzoneSloException.badRequest("INVALID_ROLLOUT_TRANSITION", "targetStage is required");
        }
        try {
            return RolloutStageState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw OzoneSloException.badRequest("INVALID_ROLLOUT_TRANSITION", "Unsupported targetStage: " + raw);
        }
    }

    public record RecordOzoneSampleRequest(
            String sampleId,
            String endpoint,
            String trafficSource,
            Integer statusCode,
            Long responseTimeMs,
            Boolean dataQualityValid,
            String releaseId
    ) {
    }

    public record ReleaseStageTransitionRequest(
            String releaseId,
            String targetStage
    ) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
