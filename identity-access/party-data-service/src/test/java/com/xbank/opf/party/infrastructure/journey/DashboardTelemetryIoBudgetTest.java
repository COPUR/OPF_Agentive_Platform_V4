package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.DashboardTelemetryService;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryDashboardTelemetryAdapter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-DASH-UI")})
class DashboardTelemetryIoBudgetTest {

    @Test
    void dashboardSummaryAndTestHealthRemainBoundedAndFast() {
        InMemoryDashboardTelemetryAdapter adapter = new InMemoryDashboardTelemetryAdapter(
                new InMemoryConsentRepository(),
                new InMemoryTppApplicationRepository(),
                new InMemoryVrpRepositoryAdapter(),
                new InMemoryTrustFrameworkRepositoryAdapter()
        );
        DashboardTelemetryService service = new DashboardTelemetryService(adapter, 2, true);
        service.recordTestHealth(new DashboardTestHealthSnapshot(
                "PASS", 90.5, 140, 33, 62, List.of("flaky-1", "flaky-2"),
                "regression/MVP-3.manifest", Instant.now()));

        long startMs = System.currentTimeMillis();
        assertThat(service.getDashboardSummary().conformanceSpecReleases()).hasSize(2);
        assertThat(service.getTestHealth().flakyTests()).hasSize(2);
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void dashboardTelemetryHasNoUnboundedFilesystemScans() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/DashboardTelemetryService.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/DashboardTelemetryController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
