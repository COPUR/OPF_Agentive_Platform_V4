package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.InsuranceOrchestrationService;
import com.xbank.opf.party.domain.model.InsuranceSector;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryInsuranceRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmInsurancePayloadCipherAdapter;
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
 * Layer 1 static and I/O budget guard for OF-J4 Insurance comparison to issuance (scale-testing-strategy).
 */
@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J4")})
class InsuranceIoBudgetTest {

    @Test
    void insuranceQueriesRemainBoundedByConfiguredMaxItemsAndLatencyBudget() {
        PartyModuleProperties props = new PartyModuleProperties();
        assertThat(props.getInsurance().getMaxItems()).isEqualTo(50);
        assertThat(props.getInsurance().isEnabled()).isTrue();

        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        InMemoryInsuranceRepositoryAdapter repo = new InMemoryInsuranceRepositoryAdapter();
        AesGcmInsurancePayloadCipherAdapter cipher = new AesGcmInsurancePayloadCipherAdapter();
        InsuranceOrchestrationService fullService = new InsuranceOrchestrationService(
                consentService, repo, cipher, props.getInsurance().getMaxItems(), props.getInsurance().isEnabled());

        var consent = consentService.createConsent("insurance", Duration.ofMinutes(15));
        String consentId = consentService.authorizeConsent(consent.consentId()).consentId();

        long startNs = System.nanoTime();
        var policies = fullService.listPolicies(consentId);
        fullService.requestQuotes(consentId, "k-iob-1", InsuranceSector.MOTOR, "Basic",
                new BigDecimal("60000.00"), "AED", List.of("LFI-SUKOON"));
        fullService.requestQuotes(consentId, "k-iob-2", InsuranceSector.TRAVEL, "World",
                new BigDecimal("20000.00"), "AED", List.of("LFI-ADNIC"));
        var quoteRequests = fullService.listQuoteRequests(consentId);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

        assertThat(policies).hasSize(2);
        assertThat(quoteRequests).hasSize(2);
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        InsuranceOrchestrationService oneCap = new InsuranceOrchestrationService(consentService, repo, cipher, 1, true);
        assertThat(oneCap.listPolicies(consentId)).hasSize(1);
        assertThat(oneCap.listQuoteRequests(consentId)).hasSize(1);
    }

    @Test
    void insuranceServiceAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        List<Path> files = Stream.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/InsuranceOrchestrationService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/InsuranceController.java")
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
