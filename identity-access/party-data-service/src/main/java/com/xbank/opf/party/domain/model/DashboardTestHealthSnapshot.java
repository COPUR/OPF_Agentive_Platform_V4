package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * OPF-36 / P1-23: CI test health snapshot surfaced on the Open Finance dashboard.
 */
public record DashboardTestHealthSnapshot(
        String lastCiResult,
        double measuredCoveragePct,
        int unitTestsCount,
        int integrationTestsCount,
        int regressionTestsCount,
        List<String> flakyTests,
        String manifest,
        Instant recordedAt
) {
    public DashboardTestHealthSnapshot {
        if (lastCiResult == null || lastCiResult.isBlank()) {
            throw new DashboardTelemetryValidationException("lastCiResult is required");
        }
        lastCiResult = lastCiResult.trim().toUpperCase(Locale.ROOT);
        if (measuredCoveragePct < 0.0 || measuredCoveragePct > 100.0) {
            throw new DashboardTelemetryValidationException("measuredCoveragePct must be between 0 and 100");
        }
        if (unitTestsCount < 0 || integrationTestsCount < 0 || regressionTestsCount < 0) {
            throw new DashboardTelemetryValidationException("Test counts must be non-negative");
        }
        flakyTests = flakyTests == null ? List.of() : List.copyOf(flakyTests);
        manifest = manifest == null || manifest.isBlank() ? "regression/MVP-3.manifest" : manifest.trim();
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }

    public DashboardTestHealthSnapshot withBoundedFlakyTests(int maxItems) {
        int cap = Math.max(1, maxItems);
        List<String> bounded = flakyTests.size() > cap ? flakyTests.subList(0, cap) : flakyTests;
        return new DashboardTestHealthSnapshot(
                lastCiResult, measuredCoveragePct, unitTestsCount, integrationTestsCount,
                regressionTestsCount, bounded, manifest, recordedAt);
    }
}
