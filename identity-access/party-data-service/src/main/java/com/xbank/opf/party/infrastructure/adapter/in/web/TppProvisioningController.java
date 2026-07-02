package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ProvisionTppUseCase;
import com.xbank.opf.party.application.port.in.TppProvisioningCommand;
import com.xbank.opf.party.application.port.in.TppProvisioningResult;
import com.xbank.opf.party.domain.model.TppAdmissionException;
import com.xbank.opf.party.domain.model.TppApplication;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/keycloak")
public class TppProvisioningController {
    private final ProvisionTppUseCase provisionTppUseCase;

    public TppProvisioningController(ProvisionTppUseCase provisionTppUseCase) {
        this.provisionTppUseCase = provisionTppUseCase;
    }

    /**
     * Endpoint triggered by the Mediator Layer after the Cognitive Layer
     * has produced a TPP admission recommendation and evidence bundle.
     */
    @PostMapping("/provision")
    public ResponseEntity<TppProvisioningResponse> provisionOAuthClient(
            @RequestBody(required = false) TppProvisioningRequest request
    ) {
        TppProvisioningRequest provisioningRequest = request == null ? TppProvisioningRequest.defaults() : request;
        TppProvisioningResult result = provisionTppUseCase.provisionTpp(provisioningRequest.toCommand());
        HttpStatus status = result.credentialsIssued() ? HttpStatus.CREATED : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(TppProvisioningResponse.from(result));
    }

    @ExceptionHandler({TppAdmissionException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(RuntimeException exception) {
        return new ErrorResponse("INVALID_TPP_ADMISSION_REQUEST", exception.getMessage());
    }

    public record TppProvisioningRequest(
            String tppName,
            String requestedScopes,
            Double riskScore,
            String reviewer,
            String reviewerDecision,
            List<EvidenceItemRequest> evidence
    ) {
        static TppProvisioningRequest defaults() {
            return new TppProvisioningRequest("Default_TPP", null, null, null, null, List.of());
        }

        TppProvisioningCommand toCommand() {
            return new TppProvisioningCommand(
                    tppName == null || tppName.isBlank() ? "Default_TPP" : tppName,
                    requestedScopes,
                    riskScore,
                    reviewer,
                    reviewerDecision,
                    evidence == null
                            ? List.of()
                            : evidence.stream()
                                    .map(item -> new TppProvisioningCommand.EvidenceItem(
                                            item.evidenceType(),
                                            item.reference()
                                    ))
                                    .toList()
            );
        }
    }

    public record EvidenceItemRequest(String evidenceType, String reference) {
    }

    public record TppProvisioningResponse(
            String applicationId,
            String tppName,
            String requestedScopes,
            Double riskScore,
            String riskRating,
            String admissionStatus,
            String reviewerDecision,
            String reviewer,
            String clientId,
            String clientSecret,
            String idpProvider,
            Instant submittedAt,
            Instant decidedAt,
            Instant provisionedAt,
            int evidenceCount,
            int auditEventCount,
            String status
    ) {
        static TppProvisioningResponse from(TppProvisioningResult result) {
            TppApplication application = result.application();
            return new TppProvisioningResponse(
                    application.applicationId(),
                    application.tppName(),
                    application.requestedScope().asOAuthScope(),
                    application.riskScore(),
                    application.riskRating().name(),
                    application.status().apiValue(),
                    application.reviewerDecision().name(),
                    application.reviewer(),
                    result.client() == null ? null : result.client().clientId(),
                    result.client() == null ? null : result.client().clientSecret(),
                    application.idpProvider(),
                    application.submittedAt(),
                    application.decidedAt(),
                    application.provisionedAt(),
                    application.evidence().size(),
                    application.auditTrail().size(),
                    application.status().apiValue()
            );
        }
    }

    public record ErrorResponse(String code, String message) {
    }
}
