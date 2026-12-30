package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageBulkPayrollUseCase;
import com.xbank.opf.party.domain.model.BulkBatchNotFoundException;
import com.xbank.opf.party.domain.model.BulkCopRejectedException;
import com.xbank.opf.party.domain.model.BulkFeatureDisabledException;
import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkFileHashMismatchException;
import com.xbank.opf.party.domain.model.BulkIdempotencyConflictException;
import com.xbank.opf.party.domain.model.BulkLimitExceededException;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.domain.model.BulkStateConflictException;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Open Finance OF-J3 Corporate Payroll and Supplier Batch controller (OF-11, OF-14, OF-19):
 * SHA-256 file hash audit, Confirmation of Payee, dual distinct operator approval,
 * execution, and item reconciliation.
 */
@RestController
public class BulkPayrollController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final ManageBulkPayrollUseCase manageBulkPayrollUseCase;

    public BulkPayrollController(ManageBulkPayrollUseCase manageBulkPayrollUseCase) {
        this.manageBulkPayrollUseCase = manageBulkPayrollUseCase;
    }

    @PostMapping("/open-banking/v3.1/bulk/batches")
    public ResponseEntity<BatchResponse> prepareBatch(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody PrepareBatchRequest request
    ) {
        if (request == null || request.items() == null) {
            throw new IllegalArgumentException("Bulk batch payload and items are required");
        }
        List<BulkPaymentItem> domainItems = request.items().stream()
                .map(i -> BulkPaymentItem.of(i.itemId(), i.creditorName(), i.creditorIban(), i.amount(), i.currency()))
                .toList();
        BulkPayrollBatch batch = manageBulkPayrollUseCase.prepareBatch(
                consentId,
                idempotencyKey,
                request.batchReference(),
                request.fileFormat(),
                request.declaredFileHash(),
                domainItems
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(BatchResponse.from(batch));
    }

    @PostMapping("/open-banking/v3.1/bulk/batches/{batchId}/cop-check")
    public ResponseEntity<BatchResponse> runConfirmationOfPayee(
            @PathVariable String batchId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        BulkPayrollBatch batch = manageBulkPayrollUseCase.runConfirmationOfPayee(consentId, batchId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(BatchResponse.from(batch));
    }

    @PostMapping("/internal/sca/bulk/batches/{batchId}/approvals")
    public ResponseEntity<BatchResponse> approveBatch(
            @PathVariable String batchId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            Authentication authentication
    ) {
        String operatorId = resolveAuthenticatedOperator(authentication);
        BulkPayrollBatch batch = manageBulkPayrollUseCase.approveBatch(batchId, operatorId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(BatchResponse.from(batch));
    }

    private static String resolveAuthenticatedOperator(Authentication authentication) {
        if (authentication == null) {
            throw new IllegalArgumentException("Authenticated operator subject is required for dual approval");
        }
        String candidate = authentication instanceof JwtAuthenticationToken jwtAuth
                && jwtAuth.getToken().getSubject() != null
                && !jwtAuth.getToken().getSubject().isBlank()
                ? jwtAuth.getToken().getSubject()
                : authentication.getName();
        if (candidate == null || candidate.isBlank()) {
            throw new IllegalArgumentException("Authenticated operator subject is required for dual approval");
        }
        return candidate;
    }

    @PostMapping("/open-banking/v3.1/bulk/batches/{batchId}/execute")
    public ResponseEntity<BatchResponse> executeBatch(
            @PathVariable String batchId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        BulkPayrollBatch batch = manageBulkPayrollUseCase.executeBatch(consentId, batchId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(BatchResponse.from(batch));
    }

    @GetMapping("/open-banking/v3.1/bulk/batches/{batchId}/reconciliation")
    public ResponseEntity<BatchResponse> getReconciliation(
            @PathVariable String batchId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        BulkPayrollBatch batch = manageBulkPayrollUseCase.getReconciliation(consentId, batchId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(BatchResponse.from(batch));
    }

    @GetMapping("/open-banking/v3.1/bulk/batches")
    public ResponseEntity<BatchListResponse> listBatches(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<BatchResponse> items = manageBulkPayrollUseCase.listBatches(consentId).stream()
                .map(BatchResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new BatchListResponse(items, items.size()));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleConsentNotFound(ConsentNotFoundException ex) {
        return new ErrorResponse("CONSENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(BulkBatchNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleBatchNotFound(BulkBatchNotFoundException ex) {
        return new ErrorResponse("BULK_BATCH_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConsentState(ConsentStateException ex) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(BulkStateConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleBulkConflict(BulkStateConflictException ex) {
        return new ErrorResponse("BULK_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(BulkIdempotencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleIdempotencyConflict(BulkIdempotencyConflictException ex) {
        return new ErrorResponse("IDEMPOTENCY_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InvalidConsentScopeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleInsufficientScope(InvalidConsentScopeException ex) {
        return new ErrorResponse("CONSENT_SCOPE_INSUFFICIENT", ex.getMessage());
    }

    @ExceptionHandler(BulkFileHashMismatchException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleHashMismatch(BulkFileHashMismatchException ex) {
        return new ErrorResponse("BULK_FILE_HASH_MISMATCH", ex.getMessage());
    }

    @ExceptionHandler(BulkLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(BulkLimitExceededException ex) {
        return new ErrorResponse("BULK_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(BulkCopRejectedException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleCopRejected(BulkCopRejectedException ex) {
        return new ErrorResponse("BULK_COP_NO_MATCH", ex.getMessage());
    }

    @ExceptionHandler(BulkFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleFeatureDisabled(BulkFeatureDisabledException ex) {
        return new ErrorResponse("BULK_FEATURE_DISABLED", ex.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(Exception ex) {
        return new ErrorResponse("INVALID_BULK_REQUEST", ex.getMessage());
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record PrepareItemRequest(
            String itemId,
            String creditorName,
            String creditorIban,
            BigDecimal amount,
            String currency
    ) {
    }

    public record PrepareBatchRequest(
            String batchReference,
            BulkFileFormat fileFormat,
            String declaredFileHash,
            List<PrepareItemRequest> items
    ) {
    }

    public record BatchItemResponse(
            String itemId,
            String creditorName,
            String creditorIban,
            BigDecimal amount,
            String currency,
            String copResult,
            String reconciliationStatus
    ) {
        static BatchItemResponse from(BulkPaymentItem item) {
            return new BatchItemResponse(
                    item.itemId(),
                    item.creditorName(),
                    item.creditorIban(),
                    item.amount(),
                    item.currency(),
                    item.copResult() != null ? item.copResult().name() : null,
                    item.reconciliationStatus().name()
            );
        }
    }

    public record BatchResponse(
            String batchId,
            String consentId,
            String idempotencyKey,
            String batchReference,
            String fileFormat,
            String declaredFileHash,
            String auditedFileHash,
            String status,
            List<String> approverIds,
            BigDecimal totalAmount,
            List<BatchItemResponse> items,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        static BatchResponse from(BulkPayrollBatch batch) {
            return new BatchResponse(
                    batch.batchId(),
                    batch.consentId(),
                    batch.idempotencyKey(),
                    batch.batchReference(),
                    batch.fileFormat().name(),
                    batch.declaredFileHash(),
                    batch.auditedFileHash(),
                    batch.status().name(),
                    batch.approverIds(),
                    batch.totalAmount(),
                    batch.items().stream().map(BatchItemResponse::from).toList(),
                    batch.version(),
                    batch.createdAt(),
                    batch.updatedAt()
            );
        }
    }

    public record BatchListResponse(List<BatchResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
