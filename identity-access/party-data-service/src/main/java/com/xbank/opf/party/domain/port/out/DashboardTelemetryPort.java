package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.DashboardTelemetrySummary;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;

public interface DashboardTelemetryPort {
    DashboardTelemetrySummary loadSummary(int maxItems);

    DashboardTestHealthSnapshot loadTestHealth(int maxItems);

    DashboardTestHealthSnapshot saveTestHealth(DashboardTestHealthSnapshot snapshot);
}
