package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.AispDataService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Layer 1 static and I/O budget guard for AISP OF-J1 queries (scale-testing-strategy).
 */
@Tags({@Tag("mvp"), @Tag("mvp2")})
class AispIoBudgetTest {

    @Test
    void aispQueriesRemainBoundedByConfiguredMaxPageSizeAndLatencyBudget() {
        PartyModuleProperties props = new PartyModuleProperties();
        assertThat(props.getAisp().getMaxPageSize()).isEqualTo(50);

        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        AispDataService service = new AispDataService(
                consentService,
                new InMemoryAispDataAdapter(),
                props.getAisp().getMaxPageSize()
        );
        var consent = consentService.createConsent("accounts balances transactions", Duration.ofMinutes(15));
        consentService.authorizeConsent(consent.consentId());

        long startNs = System.nanoTime();
        var accounts = service.getAccounts(consent.consentId());
        var balances = service.getBalances(consent.consentId(), accounts.getFirst().accountId());
        var txs = service.getTransactions(consent.consentId(), accounts.getFirst().accountId());
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

        assertThat(accounts.size()).isLessThanOrEqualTo(props.getAisp().getMaxPageSize());
        assertThat(balances.size()).isLessThanOrEqualTo(props.getAisp().getMaxPageSize());
        assertThat(txs.size()).isLessThanOrEqualTo(props.getAisp().getMaxPageSize());
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        // Verify strict truncation below fixture size when bounded limit=1
        AispDataService singleRowService = new AispDataService(consentService, new InMemoryAispDataAdapter(), 1);
        assertThat(singleRowService.getAccounts(consent.consentId())).hasSize(1);
        assertThat(singleRowService.getBalances(consent.consentId(), "OPF-ACC-001")).hasSize(1);
        assertThat(singleRowService.getTransactions(consent.consentId(), "OPF-ACC-001")).hasSize(1);
    }

    @Test
    void aispApplicationAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        List<Path> files = Stream.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/AispDataService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/AispDataSharingController.java")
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
