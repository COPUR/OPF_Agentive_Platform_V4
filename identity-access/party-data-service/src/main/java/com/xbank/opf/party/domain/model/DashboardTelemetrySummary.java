package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * OPF-36 (OF-DASH-UI): Open Finance business and operational telemetry summary.
 */
public record DashboardTelemetrySummary(
        int totalConsents,
        int activeConsents,
        int revokedConsents,
        double revocationRatePct,
        int submittedApps,
        int provisionedApps,
        int rejectedApps,
        int activeDcrClients,
        int totalPayments,
        int acceptedPayments,
        int disputeCount,
        double avgLatencyMs,
        double p95LatencyMs,
        String conformanceStatus,
        List<String> conformanceSpecReleases,
        List<String> conformanceJourneys,
        Instant generatedAt
) {
    public DashboardTelemetrySummary {
        conformanceStatus = conformanceStatus == null || conformanceStatus.isBlank() ? "PASS" : conformanceStatus.trim();
        conformanceSpecReleases = conformanceSpecReleases == null ? List.of() : List.copyOf(conformanceSpecReleases);
        conformanceJourneys = conformanceJourneys == null ? List.of() : List.copyOf(conformanceJourneys);
        Objects.requireNonNull(generatedAt, "generatedAt is required");
    }

    public DashboardTelemetrySummary bounded(int maxItems) {
        int cap = Math.max(1, maxItems);
        List<String> releases = conformanceSpecReleases.size() > cap
                ? conformanceSpecReleases.subList(0, cap) : conformanceSpecReleases;
        List<String> journeys = conformanceJourneys.size() > cap
                ? conformanceJourneys.subList(0, cap) : conformanceJourneys;
        return new DashboardTelemetrySummary(
                totalConsents, activeConsents, revokedConsents, revocationRatePct,
                submittedApps, provisionedApps, rejectedApps, activeDcrClients,
                totalPayments, acceptedPayments, disputeCount, avgLatencyMs, p95LatencyMs,
                conformanceStatus, releases, journeys, generatedAt);
    }
}
