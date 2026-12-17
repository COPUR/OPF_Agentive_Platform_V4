package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.QueryDashboardTelemetryUseCase;
import com.xbank.opf.party.domain.model.DashboardTelemetryDisabledException;
import com.xbank.opf.party.domain.model.DashboardTelemetryLimitExceededException;
import com.xbank.opf.party.domain.model.DashboardTelemetrySummary;
import com.xbank.opf.party.domain.model.DashboardTelemetryValidationException;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;
import com.xbank.opf.party.domain.port.out.DashboardTelemetryPort;
import java.util.Objects;

/**
 * OPF-36 (OF-DASH-UI / P1-23): Orchestrates bounded dashboard operational KPIs,
 * API conformance telemetry, and CI test health reporting.
 */
public class DashboardTelemetryService implements QueryDashboardTelemetryUseCase {

    private final DashboardTelemetryPort telemetryPort;
    private final int maxItems;
    private final boolean enabled;

    public DashboardTelemetryService(
            DashboardTelemetryPort telemetryPort,
            int maxItems,
            boolean enabled
    ) {
        this.telemetryPort = Objects.requireNonNull(telemetryPort, "telemetryPort is required");
        this.maxItems = Math.max(1, maxItems);
        this.enabled = enabled;
    }

    @Override
    public DashboardTelemetrySummary getDashboardSummary() {
        requireEnabled();
        return telemetryPort.loadSummary(maxItems).bounded(maxItems);
    }

    @Override
    public DashboardTestHealthSnapshot getTestHealth() {
        requireEnabled();
        return telemetryPort.loadTestHealth(maxItems).withBoundedFlakyTests(maxItems);
    }

    @Override
    public DashboardTestHealthSnapshot recordTestHealth(DashboardTestHealthSnapshot snapshot) {
        requireEnabled();
        if (snapshot == null) {
            throw new DashboardTelemetryValidationException("Test health snapshot is required");
        }
        if (snapshot.flakyTests().size() > maxItems) {
            throw new DashboardTelemetryLimitExceededException(
                    "flakyTests exceeds configured limit: " + maxItems);
        }
        return telemetryPort.saveTestHealth(snapshot).withBoundedFlakyTests(maxItems);
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new DashboardTelemetryDisabledException(
                    "Dashboard telemetry feature is disabled via OPF_DASHBOARD_ENABLED kill switch");
        }
    }
}
