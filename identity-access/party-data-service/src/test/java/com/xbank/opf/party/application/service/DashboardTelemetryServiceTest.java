package com.xbank.opf.party.application.service;

import com.xbank.opf.party.domain.model.DashboardTelemetryDisabledException;
import com.xbank.opf.party.domain.model.DashboardTelemetryLimitExceededException;
import com.xbank.opf.party.domain.model.DashboardTelemetryValidationException;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryDashboardTelemetryAdapter;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OF-DASH-UI")})
class DashboardTelemetryServiceTest {

    private InMemoryDashboardTelemetryAdapter adapter;
    private DashboardTelemetryService service;

    @BeforeEach
    void setUp() {
        adapter = new InMemoryDashboardTelemetryAdapter(
                new InMemoryConsentRepository(),
                new InMemoryTppApplicationRepository(),
                new InMemoryVrpRepositoryAdapter(),
                new InMemoryTrustFrameworkRepositoryAdapter()
        );
        service = new DashboardTelemetryService(adapter, 3, true);
    }

    @Test
    void enforcesKillSwitchBoundsAndValidatesTestHealthSnapshots() {
        DashboardTelemetryService disabled = new DashboardTelemetryService(adapter, 3, false);
        assertThatThrownBy(disabled::getDashboardSummary)
                .isInstanceOf(DashboardTelemetryDisabledException.class);
        assertThatThrownBy(disabled::getTestHealth)
                .isInstanceOf(DashboardTelemetryDisabledException.class);

        // Reject negative coverage or negative counts
        assertThatThrownBy(() -> service.recordTestHealth(new DashboardTestHealthSnapshot(
                "PASS", -1.0, 10, 2, 5, List.of(), "regression/MVP-3.manifest", Instant.now())))
                .isInstanceOf(DashboardTelemetryValidationException.class);

        // Reject flakyTests > maxItems (3) with 422
        assertThatThrownBy(() -> service.recordTestHealth(new DashboardTestHealthSnapshot(
                "WARN", 91.0, 100, 30, 50, List.of("t1", "t2", "t3", "t4"),
                "regression/MVP-3.manifest", Instant.now())))
                .isInstanceOf(DashboardTelemetryLimitExceededException.class);

        DashboardTestHealthSnapshot recorded = service.recordTestHealth(new DashboardTestHealthSnapshot(
                "PASS", 91.2, 140, 33, 62, List.of(), "regression/MVP-3.manifest", Instant.now()));
        assertThat(recorded.measuredCoveragePct()).isEqualTo(91.2);
        assertThat(service.getDashboardSummary().conformanceStatus()).isEqualTo("PASS");
    }
}
