package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.BulkBatchStatus;
import com.xbank.opf.party.domain.model.BulkCopRejectedException;
import com.xbank.opf.party.domain.model.BulkFeatureDisabledException;
import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkFileHashMismatchException;
import com.xbank.opf.party.domain.model.BulkIdempotencyConflictException;
import com.xbank.opf.party.domain.model.BulkLimitExceededException;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.domain.model.BulkStateConflictException;
import com.xbank.opf.party.domain.model.CopMatchResult;
import com.xbank.opf.party.domain.port.out.BulkBatchRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBulkBatchRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConfirmationOfPayeeAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J3")})
class BulkPayrollServiceTest {

    private ConsentManagementService consentService;
    private InMemoryBulkBatchRepositoryAdapter batchRepo;
    private InMemoryConfirmationOfPayeeAdapter copAdapter;
    private BulkPayrollService bulkService;
    private String authorizedConsentId;

    @BeforeEach
    void setUp() {
        consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        batchRepo = new InMemoryBulkBatchRepositoryAdapter();
        copAdapter = new InMemoryConfirmationOfPayeeAdapter();
        bulkService = new BulkPayrollService(consentService, batchRepo, copAdapter, 10, true);

        var consent = consentService.createConsent("payments", Duration.ofMinutes(15));
        authorizedConsentId = consentService.authorizeConsent(consent.consentId()).consentId();
    }

    @Test
    void enforcesKillSwitchBoundedBatchSizeAndHashAudit() {
        BulkPayrollService disabled = new BulkPayrollService(consentService, batchRepo, copAdapter, 10, false);
        assertThatThrownBy(() -> disabled.listBatches(authorizedConsentId))
                .isInstanceOf(BulkFeatureDisabledException.class);

        assertThatThrownBy(() -> new BulkPayrollService(consentService, batchRepo, copAdapter, 0, true))
                .isInstanceOf(IllegalArgumentException.class);

        List<BulkPaymentItem> twoItems = List.of(
                BulkPaymentItem.of("I-1", "DEWA", "AE070331234567890123456", new BigDecimal("100.00"), "AED"),
                BulkPaymentItem.of("I-2", "ETISALAT", "AE490339876543210987654", new BigDecimal("200.00"), "AED")
        );
        BulkPayrollService oneItemCap = new BulkPayrollService(consentService, batchRepo, copAdapter, 1, true);
        String twoHash = BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.CSV, "B-CAP", twoItems);

        assertThatThrownBy(() -> oneItemCap.prepareBatch(
                authorizedConsentId, "k-cap", "B-CAP", BulkFileFormat.CSV, twoHash, twoItems))
                .isInstanceOf(BulkLimitExceededException.class);

        assertThatThrownBy(() -> bulkService.prepareBatch(
                authorizedConsentId, "k-badhash", "B-HASH", BulkFileFormat.JSON, "f".repeat(64), twoItems))
                .isInstanceOf(BulkFileHashMismatchException.class);
    }

    @Test
    void rejectsIdempotencyConflictsCloseMatchAndNoMatchAndEnforcesCasBeforeExecution() {
        List<BulkPaymentItem> validItems = List.of(
                BulkPaymentItem.of("I-1", "DEWA", "AE070331234567890123456", new BigDecimal("100.00"), "AED")
        );
        String hash = BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.PAIN_001, "PAY-1", validItems);
        BulkPayrollBatch prepared = bulkService.prepareBatch(
                authorizedConsentId, "k-pay-1", "PAY-1", BulkFileFormat.PAIN_001, hash, validItems);
        assertThat(prepared.status()).isEqualTo(BulkBatchStatus.PREPARED);

        assertThatThrownBy(() -> bulkService.prepareBatch(
                authorizedConsentId, "k-pay-1", "PAY-2", BulkFileFormat.PAIN_001, "a".repeat(64), validItems))
                .isInstanceOf(BulkIdempotencyConflictException.class);

        BulkPayrollBatch copChecked = bulkService.runConfirmationOfPayee(authorizedConsentId, prepared.batchId());
        assertThat(copChecked.status()).isEqualTo(BulkBatchStatus.COP_VERIFIED);

        // Cannot execute before dual approval
        assertThatThrownBy(() -> bulkService.executeBatch(authorizedConsentId, prepared.batchId()))
                .isInstanceOf(BulkStateConflictException.class);

        bulkService.approveBatch(prepared.batchId(), "maker-1");
        assertThatThrownBy(() -> bulkService.approveBatch(prepared.batchId(), "maker-1"))
                .isInstanceOf(BulkStateConflictException.class);
        bulkService.approveBatch(prepared.batchId(), "checker-2");

        // Optimistic CAS failure blocks settlement before state commit
        BulkBatchRepositoryPort staleCasRepo = new InMemoryBulkBatchRepositoryAdapter() {
            @Override
            public boolean compareAndSetBatch(BulkPayrollBatch updated, long expectedVersion) {
                return false;
            }
        };
        BulkPayrollService staleService = new BulkPayrollService(consentService, staleCasRepo, copAdapter, 10, true);
        BulkPayrollBatch staleBatch = staleService.prepareBatch(
                authorizedConsentId, "k-stale", "PAY-STALE", BulkFileFormat.PAIN_001,
                BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.PAIN_001, "PAY-STALE", validItems),
                validItems);
        assertThatThrownBy(() -> staleService.runConfirmationOfPayee(authorizedConsentId, staleBatch.batchId()))
                .isInstanceOf(BulkStateConflictException.class);

        // Blocked NO_MATCH batch cannot execute
        List<BulkPaymentItem> noMatchItems = List.of(
                BulkPaymentItem.of("I-NO", "Unknown", "AE990000000000000000001", new BigDecimal("50.00"), "AED")
        );
        BulkPayrollBatch blocked = bulkService.prepareBatch(
                authorizedConsentId, "k-nomatch", "PAY-NO", BulkFileFormat.CSV,
                BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.CSV, "PAY-NO", noMatchItems),
                noMatchItems);
        BulkPayrollBatch afterCop = bulkService.runConfirmationOfPayee(authorizedConsentId, blocked.batchId());
        assertThat(afterCop.status()).isEqualTo(BulkBatchStatus.BLOCKED);
        assertThatThrownBy(() -> bulkService.executeBatch(authorizedConsentId, blocked.batchId()))
                .isInstanceOf(BulkCopRejectedException.class);

        assertThat(copAdapter.verifyPayee("Close Payee", "AE550000000000000000001")).isEqualTo(CopMatchResult.CLOSE_MATCH);
    }
}
