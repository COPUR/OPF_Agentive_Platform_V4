package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageBulkPayrollUseCase;
import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.domain.model.BulkBatchNotFoundException;
import com.xbank.opf.party.domain.model.BulkFeatureDisabledException;
import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkIdempotencyConflictException;
import com.xbank.opf.party.domain.model.BulkLimitExceededException;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.domain.model.BulkStateConflictException;
import com.xbank.opf.party.domain.model.CopMatchResult;
import com.xbank.opf.party.domain.port.out.BulkBatchRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConfirmationOfPayeePort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates OF-J3 Corporate Payroll and Supplier Bulk batches: SHA-256 file hash audit,
 * Confirmation of Payee, dual distinct operator approval, CAS execution, and item reconciliation.
 */
public class BulkPayrollService implements ManageBulkPayrollUseCase {

    private static final String REQUIRED_PAYMENT_SCOPE = "payments";

    private final ManageConsentUseCase manageConsentUseCase;
    private final BulkBatchRepositoryPort batchRepositoryPort;
    private final ConfirmationOfPayeePort confirmationOfPayeePort;
    private final int maxItems;
    private final boolean bulkEnabled;
    private final Clock clock;

    public BulkPayrollService(
            ManageConsentUseCase manageConsentUseCase,
            BulkBatchRepositoryPort batchRepositoryPort,
            ConfirmationOfPayeePort confirmationOfPayeePort,
            int maxItems,
            boolean bulkEnabled
    ) {
        this(manageConsentUseCase, batchRepositoryPort, confirmationOfPayeePort, maxItems, bulkEnabled,
                Clock.systemUTC());
    }

    BulkPayrollService(
            ManageConsentUseCase manageConsentUseCase,
            BulkBatchRepositoryPort batchRepositoryPort,
            ConfirmationOfPayeePort confirmationOfPayeePort,
            int maxItems,
            boolean bulkEnabled,
            Clock clock
    ) {
        this.manageConsentUseCase = Objects.requireNonNull(manageConsentUseCase, "manageConsentUseCase is required");
        this.batchRepositoryPort = Objects.requireNonNull(batchRepositoryPort, "batchRepositoryPort is required");
        this.confirmationOfPayeePort = Objects.requireNonNull(
                confirmationOfPayeePort, "confirmationOfPayeePort is required");
        if (maxItems < 1) {
            throw new IllegalArgumentException("maxItems must be >= 1");
        }
        this.maxItems = maxItems;
        this.bulkEnabled = bulkEnabled;
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public BulkPayrollBatch prepareBatch(
            String consentId,
            String idempotencyKey,
            String batchReference,
            BulkFileFormat fileFormat,
            String declaredFileHash,
            List<BulkPaymentItem> items
    ) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        String normalizedKey = requireNonBlank(idempotencyKey, "Idempotency-Key header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_PAYMENT_SCOPE);

        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Bulk batch items must not be empty");
        }
        if (items.size() > maxItems) {
            throw new BulkLimitExceededException(
                    "Bulk batch item count " + items.size() + " exceeds configured cap " + maxItems);
        }

        String fingerprint = BulkPayrollBatch.computeRequestFingerprint(
                batchReference, fileFormat, declaredFileHash, items);
        Optional<BulkPayrollBatch> existing = batchRepositoryPort.findBatchByIdempotencyKey(
                normalizedConsentId, normalizedKey);
        if (existing.isPresent()) {
            if (!existing.get().requestFingerprint().equals(fingerprint)) {
                throw new BulkIdempotencyConflictException(
                        "Idempotency-Key already used with a different bulk payload: " + normalizedKey);
            }
            return existing.get();
        }

        Instant now = clock.instant();
        BulkPayrollBatch batch = BulkPayrollBatch.prepare(
                "bulk-" + UUID.randomUUID(),
                normalizedConsentId,
                normalizedKey,
                batchReference,
                fileFormat,
                declaredFileHash,
                items,
                now
        );
        return batchRepositoryPort.saveBatch(batch);
    }

    @Override
    public BulkPayrollBatch runConfirmationOfPayee(String consentId, String batchId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_PAYMENT_SCOPE);
        BulkPayrollBatch batch = loadBatchForConsent(normalizedConsentId, batchId);

        List<BulkPaymentItem> assessed = batch.items().stream()
                .map(item -> {
                    CopMatchResult match = confirmationOfPayeePort.verifyPayee(
                            item.creditorName(), item.creditorIban());
                    return item.withCopAssessment(match);
                })
                .toList();

        BulkPayrollBatch updated = batch.applyCopResults(assessed, clock.instant());
        if (!batchRepositoryPort.compareAndSetBatch(updated, batch.version())) {
            throw new BulkStateConflictException("Concurrent modification on bulk batch: " + batchId);
        }
        return updated;
    }

    @Override
    public BulkPayrollBatch approveBatch(String batchId, String operatorId) {
        requireFeatureEnabled();
        String normalizedBatchId = requireNonBlank(batchId, "batchId is required");
        BulkPayrollBatch batch = batchRepositoryPort.findBatchById(normalizedBatchId)
                .orElseThrow(() -> new BulkBatchNotFoundException("Bulk batch not found: " + normalizedBatchId));
        manageConsentUseCase.validateAuthorizedConsent(batch.consentId(), REQUIRED_PAYMENT_SCOPE);

        BulkPayrollBatch updated = batch.addApproval(operatorId, clock.instant());
        if (!batchRepositoryPort.compareAndSetBatch(updated, batch.version())) {
            throw new BulkStateConflictException("Concurrent modification during approval on bulk batch: " + batchId);
        }
        return updated;
    }

    @Override
    public BulkPayrollBatch executeBatch(String consentId, String batchId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_PAYMENT_SCOPE);
        BulkPayrollBatch batch = loadBatchForConsent(normalizedConsentId, batchId);

        BulkPayrollBatch executed = batch.execute(clock.instant());
        if (!batchRepositoryPort.compareAndSetBatch(executed, batch.version())) {
            throw new BulkStateConflictException("Concurrent modification during execution on bulk batch: " + batchId);
        }
        return executed;
    }

    @Override
    public BulkPayrollBatch getReconciliation(String consentId, String batchId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_PAYMENT_SCOPE);
        return loadBatchForConsent(normalizedConsentId, batchId);
    }

    @Override
    public List<BulkPayrollBatch> listBatches(String consentId) {
        requireFeatureEnabled();
        String normalizedConsentId = requireNonBlank(consentId, "X-Consent-ID header is required");
        manageConsentUseCase.validateAuthorizedConsent(normalizedConsentId, REQUIRED_PAYMENT_SCOPE);
        return batchRepositoryPort.findBatchesByConsent(normalizedConsentId, maxItems);
    }

    private BulkPayrollBatch loadBatchForConsent(String consentId, String batchId) {
        String normalizedBatchId = requireNonBlank(batchId, "batchId is required");
        BulkPayrollBatch batch = batchRepositoryPort.findBatchById(normalizedBatchId)
                .orElseThrow(() -> new BulkBatchNotFoundException("Bulk batch not found: " + normalizedBatchId));
        if (!batch.consentId().equals(consentId)) {
            throw new BulkBatchNotFoundException(
                    "Bulk batch " + normalizedBatchId + " does not belong to consent " + consentId);
        }
        return batch;
    }

    private void requireFeatureEnabled() {
        if (!bulkEnabled) {
            throw new BulkFeatureDisabledException("Bulk payroll feature is disabled by kill switch (OPF_BULK_ENABLED=false)");
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
