package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.DashboardTelemetrySummary;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;

public interface QueryDashboardTelemetryUseCase {
    DashboardTelemetrySummary getDashboardSummary();

    DashboardTestHealthSnapshot getTestHealth();

    DashboardTestHealthSnapshot recordTestHealth(DashboardTestHealthSnapshot snapshot);
}
