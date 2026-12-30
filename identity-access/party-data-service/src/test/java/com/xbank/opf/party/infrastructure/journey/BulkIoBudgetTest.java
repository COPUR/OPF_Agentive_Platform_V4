package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.BulkPayrollService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBulkBatchRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConfirmationOfPayeeAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Layer 1 static and I/O budget guard for OF-J3 Corporate Payroll & Supplier Bulk operations (scale-testing-strategy).
 */
@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J3")})
class BulkIoBudgetTest {

    @Test
    void bulkQueriesRemainBoundedByConfiguredMaxItemsAndLatencyBudget() {
        PartyModuleProperties props = new PartyModuleProperties();
        assertThat(props.getBulk().getMaxItems()).isEqualTo(50);
        assertThat(props.getBulk().isEnabled()).isTrue();

        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        InMemoryBulkBatchRepositoryAdapter repo = new InMemoryBulkBatchRepositoryAdapter();
        InMemoryConfirmationOfPayeeAdapter cop = new InMemoryConfirmationOfPayeeAdapter();
        BulkPayrollService fullService = new BulkPayrollService(
                consentService,
                repo,
                cop,
                props.getBulk().getMaxItems(),
                props.getBulk().isEnabled()
        );
        var consent = consentService.createConsent("payments", Duration.ofMinutes(15));
        String consentId = consentService.authorizeConsent(consent.consentId()).consentId();

        List<BulkPaymentItem> item1 = List.of(
                BulkPaymentItem.of("E-1", "DEWA", "AE070331234567890123456", new BigDecimal("100.00"), "AED"));
        List<BulkPaymentItem> item2 = List.of(
                BulkPaymentItem.of("E-2", "ETISALAT", "AE490339876543210987654", new BigDecimal("200.00"), "AED"));
        fullService.prepareBatch(consentId, "k-b-1", "REF-1", BulkFileFormat.CSV,
                BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.CSV, "REF-1", item1), item1);
        fullService.prepareBatch(consentId, "k-b-2", "REF-2", BulkFileFormat.CSV,
                BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.CSV, "REF-2", item2), item2);

        long startNs = System.nanoTime();
        var batches = fullService.listBatches(consentId);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

        assertThat(batches).hasSize(2);
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        // Verify strict truncation below 2-batch fixture size when maxItems=1
        BulkPayrollService singleBatchService = new BulkPayrollService(consentService, repo, cop, 1, true);
        assertThat(singleBatchService.listBatches(consentId)).hasSize(1);
    }

    @Test
    void bulkApplicationAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        List<Path> files = Stream.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/BulkPayrollService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/BulkPayrollController.java")
        ).toList();
        for (Path file : files) {
            String src = Files.readString(file);
            assertThat(src)
                    .doesNotContain("Files.walk(")
                    .doesNotContain("Files.list(")
                    .doesNotContain(".listFiles(");
        }
    }
}
