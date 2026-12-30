package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.WebhookNotificationService;
import com.xbank.opf.party.infrastructure.adapter.out.messaging.DryRunWebhookTransportAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryWebhookRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.HmacWebhookSignerAdapter;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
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
 * Layer 1 static and I/O budget guard for OF-21 Signed Webhooks & Retries (scale-testing-strategy).
 */
@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-21")})
class WebhookIoBudgetTest {

    @Test
    void webhookQueriesRemainBoundedByConfiguredMaxItemsAndLatencyBudget() {
        PartyModuleProperties props = new PartyModuleProperties();
        assertThat(props.getWebhooks().getMaxItems()).isEqualTo(50);
        assertThat(props.getWebhooks().getMaxRetryAttempts()).isEqualTo(3);
        assertThat(props.getWebhooks().isEnabled()).isTrue();

        ConsentManagementService consentService = new ConsentManagementService(new InMemoryConsentRepository(), 15);
        InMemoryWebhookRepositoryAdapter repo = new InMemoryWebhookRepositoryAdapter();
        HmacWebhookSignerAdapter signer = new HmacWebhookSignerAdapter();
        DryRunWebhookTransportAdapter transport = new DryRunWebhookTransportAdapter();
        WebhookNotificationService fullService = new WebhookNotificationService(
                consentService,
                repo,
                signer,
                transport,
                props.getWebhooks().getMaxItems(),
                props.getWebhooks().getMaxRetryAttempts(),
                props.getWebhooks().isEnabled()
        );

        var consent = consentService.createConsent("webhooks", Duration.ofMinutes(15));
        String consentId = consentService.authorizeConsent(consent.consentId()).consentId();
        var s1 = fullService.registerSubscription(consentId, "k-wio-1", "https://wh1.xbank.test/cb",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1");
        fullService.registerSubscription(consentId, "k-wio-2", "https://wh2.xbank.test/cb",
                List.of("ae.opf.consent.revoked.v1"), "hmac-1");
        fullService.dispatchEvent(s1.subscriptionId(), "ce-wio-1", "ae.opf.consent.revoked.v1",
                consentId, null, "{\"a\":1}");
        fullService.dispatchEvent(s1.subscriptionId(), "ce-wio-2", "ae.opf.consent.revoked.v1",
                consentId, null, "{\"a\":2}");

        long startNs = System.nanoTime();
        var subs = fullService.listSubscriptions(consentId);
        var delivs = fullService.listDeliveries(consentId);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

        assertThat(subs).hasSize(2);
        assertThat(delivs).hasSize(2);
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        WebhookNotificationService oneCap = new WebhookNotificationService(
                consentService, repo, signer, transport, 1, 3, true);
        assertThat(oneCap.listSubscriptions(consentId)).hasSize(1);
        assertThat(oneCap.listDeliveries(consentId)).hasSize(1);
    }

    @Test
    void webhookServiceAndControllerHaveNoUnboundedFilesystemScans() throws IOException {
        List<Path> files = Stream.of(
                Path.of("src/main/java/com/xbank/opf/party/application/service/WebhookNotificationService.java"),
                Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/WebhookNotificationController.java")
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
