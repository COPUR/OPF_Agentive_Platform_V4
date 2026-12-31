package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.OzoneServiceLevelMonitorService;
import com.xbank.opf.party.domain.model.OzoneServiceLevelPolicy;
import com.xbank.opf.party.domain.model.OzoneSloEvaluationReport;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.OzoneTrafficSource;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryOzoneSloMonitoringAdapter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-75")})
class OzoneServiceLevelIoBudgetTest {

    @Test
    void sampleRecordingExecutesZeroHotPathQueriesAndEvaluationUsesSingleSnapshotWithinLatencyBudget() {
        InMemoryOzoneSloMonitoringAdapter adapter = new InMemoryOzoneSloMonitoringAdapter();
        OzoneServiceLevelMonitorService service = new OzoneServiceLevelMonitorService(
                adapter,
                OzoneServiceLevelPolicy.defaultUaeOpenFinanceV21(),
                5000,
                200,
                true,
                Clock.fixed(Instant.parse("2026-12-31T15:00:00Z"), ZoneOffset.UTC)
        );

        long hotStart = System.nanoTime();
        for (int i = 0; i < 600; i++) {
            OzoneTrafficSource src = (i % 3 == 0) ? OzoneTrafficSource.SYNTHETIC : OzoneTrafficSource.LIVE;
            String ep = (i % 2 == 0) ? "GET /hello-mtls" : "GET /open-banking/v3.1/aisp/accounts";
            service.recordTrafficSample(new OzoneTrafficSample(
                    "io-smp-" + i,
                    ep,
                    src,
                    200,
                    80L + (i % 40),
                    true,
                    null,
                    Instant.parse("2026-12-31T15:00:00Z")
            ));
        }
        long hotElapsedMs = (System.nanoTime() - hotStart) / 1_000_000L;

        assertThat(adapter.hotPathQueryCount()).isZero();
        assertThat(adapter.snapshotReadQueryCount()).isZero();
        assertThat(hotElapsedMs).isLessThanOrEqualTo(250L);

        long evalStart = System.nanoTime();
        OzoneSloEvaluationReport report = service.evaluateServiceLevels(Optional.empty());
        long evalElapsedMs = (System.nanoTime() - evalStart) / 1_000_000L;

        assertThat(adapter.snapshotReadQueryCount()).isEqualTo(1L);
        assertThat(report.overallCompliant()).isTrue();
        assertThat(report.totalSamples()).isEqualTo(600L);
        assertThat(evalElapsedMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void ozoneSloSliceContainsNoFilesystemScansOrRawConsoleCalls() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/OzoneServiceLevelMonitorService.java");
        Path adapter = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/out/telemetry/InMemoryOzoneSloMonitoringAdapter.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/OzoneServiceLevelController.java");
        for (Path p : new Path[]{svc, adapter, ctrl}) {
            String src = Files.readString(p);
            assertThat(src).doesNotContain("Files.walk", "Files.list", "java.io.File", "System.out", "System.err");
        }
    }
}
