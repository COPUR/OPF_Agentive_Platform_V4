package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.VrpBillingService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Layer 1 static and I/O budget guard for VRP OF-J2 operations (scale-testing-strategy).
 */
@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J2")})
class VrpIoBudgetTest {

    @Test
    void vrpPaymentQueriesRemainBoundedByConfiguredMaxPageSizeAndLatencyBudget() {
        PartyModuleProperties props = new PartyModuleProperties();
        assertThat(props.getVrp().getMaxPageSize()).isEqualTo(50);
        assertThat(props.getVrp().isEnabled()).isTrue();

        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        InMemoryVrpRepositoryAdapter vrpRepo = new InMemoryVrpRepositoryAdapter();
        VrpBillingService fullService = new VrpBillingService(
                consentService,
                vrpRepo,
                props.getVrp().getMaxPageSize(),
                props.getVrp().isEnabled()
        );
        var consent = consentService.createConsent("payments", Duration.ofMinutes(15));
        String consentId = consentService.authorizeConsent(consent.consentId()).consentId();
        fullService.registerMandate(
                consentId,
                new BigDecimal("200.00"),
                new BigDecimal("1000.00"),
                "AED",
                Set.of("DEWA", "ETISALAT")
        );
        fullService.submitBillPayment(consentId, "k-budget-1", "DEWA", "B-1", new BigDecimal("50.00"), "AED");
        fullService.submitBillPayment(consentId, "k-budget-2", "ETISALAT", "B-2", new BigDecimal("75.00"), "AED");

        long startNs = System.nanoTime();
        var payments = fullService.listPayments(consentId);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

        assertThat(payments).hasSize(2);
        assertThat(payments.size()).isLessThanOrEqualTo(props.getVrp().getMaxPageSize());
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        // Verify strict truncation below 2-row fixture size when limit=1
        VrpBillingService singleRowService = new VrpBillingService(consentService, vrpRepo, 1, true);
        assertThat(singleRowService.listPayments(consentId)).hasSize(1);
    }

    @Test
    void vrpApplicationAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        List<Path> files = Stream.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/VrpBillingService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/VrpBillingController.java")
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
