package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.FxRemittanceService;
import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryFxRepositoryAdapter;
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
 * Layer 1 static and I/O budget guard for OF-J5 FX Remittance (Nebras v2.2, scale-testing-strategy).
 */
@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-J5")})
class FxIoBudgetTest {

    @Test
    void fxQueriesRemainBoundedByConfiguredMaxItemsAndLatencyBudget() {
        PartyModuleProperties props = new PartyModuleProperties();
        assertThat(props.getFx().getMaxItems()).isEqualTo(50);
        assertThat(props.getFx().isEnabled()).isTrue();
        assertThat(props.getFx().getHitlThresholdAmount()).isEqualByComparingTo(new BigDecimal("50000.00"));

        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        InMemoryFxRepositoryAdapter repo = new InMemoryFxRepositoryAdapter();
        FxRemittanceService fullService = new FxRemittanceService(
                consentService,
                repo,
                props.getFx().getHitlThresholdAmount(),
                props.getFx().getMaxSingleAmount(),
                props.getFx().getMaxItems(),
                props.getFx().isEnabled()
        );

        var consent = consentService.createConsent("fx", Duration.ofMinutes(15));
        String consentId = consentService.authorizeConsent(consent.consentId()).consentId();
        FxBeneficiaryOnboarding onb = fullService.onboardBeneficiary(
                consentId, "AED_TO_USD", "Layla Hassan", "US64SVBKUS6S3300958879", "STANDARD");
        FxQuote q1 = fullService.requestQuote(consentId, "k-io-q1", "AED_TO_USD", "AED", "USD", new BigDecimal("1000.00"));
        FxQuote q2 = fullService.requestQuote(consentId, "k-io-q2", "AED_TO_USD", "AED", "USD", new BigDecimal("2000.00"));
        fullService.executeRemittance(consentId, "k-io-r1", onb.onboardingId(), q1.quoteId(), "FAMILY");
        fullService.executeRemittance(consentId, "k-io-r2", onb.onboardingId(), q2.quoteId(), "FAMILY");

        long startNs = System.nanoTime();
        var list = fullService.listRemittances(consentId);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

        assertThat(list).hasSize(2);
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        FxRemittanceService oneCap = new FxRemittanceService(
                consentService,
                repo,
                props.getFx().getHitlThresholdAmount(),
                props.getFx().getMaxSingleAmount(),
                1,
                true
        );
        assertThat(oneCap.listRemittances(consentId)).hasSize(1);
    }

    @Test
    void fxServiceAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        List<Path> files = Stream.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/FxRemittanceService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/FxRemittanceController.java")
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
