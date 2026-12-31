package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.OzoneConnectConsentEventsService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentEventsAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp3"), @Tag("OPF-71")})
class ConsentEventsIoBudgetTest {

    @Test
    void outboxListingRemainsBoundedByConfiguredMaxItemsAndLatencyBudget() {
        Instant now = Instant.parse("2026-12-31T07:00:00Z");
        InMemoryConsentRepository consentRepo = new InMemoryConsentRepository();
        InMemoryConsentEventsAdapter eventsRepo = new InMemoryConsentEventsAdapter();
        OzoneConnectConsentEventsService bounded = new OzoneConnectConsentEventsService(
                consentRepo, eventsRepo, 5, true, Clock.fixed(now, ZoneOffset.UTC));

        for (int i = 0; i < 5; i++) {
            bounded.postConsentEvent("ev-c-" + i, "c-io-" + i, "tpp-io", "ACCOUNT_ACCESS",
                    "CREATED", List.of("ReadAccountsBasic"), now.plusSeconds(600), null, now);
            bounded.patchConsentEvent("ev-a-" + i, "c-io-" + i, "AUTHORISED", null, null, now.plusSeconds(1));
        }

        long startMs = System.currentTimeMillis();
        assertThat(bounded.listOutboxEvents(100)).hasSize(5);
        assertThat(bounded.listOutboxEvents(3)).hasSize(3);
        assertThat(System.currentTimeMillis() - startMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void consentEventsServiceAndControllerHaveNoFilesystemScansOnRequestPaths() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/OzoneConnectConsentEventsService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/OzoneConnectConsentEventsController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
