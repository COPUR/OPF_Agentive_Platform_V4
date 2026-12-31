package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.ApiUsageMeteringService;
import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.MeteringCallOutcome;
import com.xbank.opf.party.domain.model.PricingSchedule;
import com.xbank.opf.party.domain.model.TppUsageBillingReport;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryAsyncApiUsageMeteringAdapter;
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

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-74")})
class ApiUsageMeteringIoBudgetTest {

    @Test
    void hotPathMeteringExecutesZeroQueriesAndReportAggregationUsesSingleBoundedReadWithinLatencyBudget() {
        InMemoryAsyncApiUsageMeteringAdapter adapter = new InMemoryAsyncApiUsageMeteringAdapter();
        ApiUsageMeteringService service = new ApiUsageMeteringService(
                adapter,
                PricingSchedule.defaultUaeOpenFinanceV21(),
                5000,
                200,
                true,
                false,
                Clock.fixed(Instant.parse("2026-12-31T12:00:00Z"), ZoneOffset.UTC)
        );

        long hotStartNanos = System.nanoTime();
        for (int i = 0; i < 500; i++) {
            String tppId = "tpp-io-" + (i % 10);
            String endpoint = (i % 2 == 0)
                    ? "GET /open-banking/v3.1/aisp/accounts"
                    : "POST /open-banking/v3.1/pisp/payments";
            MeteringCallOutcome outcome = (i % 10 == 9)
                    ? MeteringCallOutcome.CLIENT_ERROR
                    : MeteringCallOutcome.SUCCESS;
            int status = outcome == MeteringCallOutcome.SUCCESS ? 200 : 400;
            service.recordCompletedCall(new ApiCallUsageEvent(
                    "evt-io-" + i,
                    tppId,
                    endpoint,
                    "2026-12",
                    outcome,
                    status,
                    8L,
                    Instant.parse("2026-12-31T12:00:00Z")
            ));
        }
        long hotElapsedMs = (System.nanoTime() - hotStartNanos) / 1_000_000L;

        // Zero hot-path read/write storage queries during 500 API completions
        assertThat(adapter.hotPathQueryCount()).isZero();
        assertThat(adapter.reportReadQueryCount()).isZero();
        assertThat(hotElapsedMs).isLessThanOrEqualTo(250L);

        long reportStartNanos = System.nanoTime();
        TppUsageBillingReport report = service.generateBillingReport("2026-12", Optional.empty());
        long reportElapsedMs = (System.nanoTime() - reportStartNanos) / 1_000_000L;

        // Single O(1) bounded rollup snapshot read (zero N+1 queries across 10 TPPs and 20 endpoint lines)
        assertThat(adapter.reportReadQueryCount()).isEqualTo(1L);
        assertThat(report.totalCallsAcrossTpps()).isEqualTo(500L);
        assertThat(report.tppSummaries()).hasSize(10);
        assertThat(reportElapsedMs).isLessThanOrEqualTo(250L);
    }

    @Test
    void meteringSliceContainsNoFilesystemScansOrRawConsoleCalls() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/ApiUsageMeteringService.java");
        Path adapter = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/out/telemetry/InMemoryAsyncApiUsageMeteringAdapter.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ApiUsageMeteringController.java");
        for (Path p : new Path[]{svc, adapter, ctrl}) {
            String src = Files.readString(p);
            assertThat(src).doesNotContain("Files.walk", "Files.list", "java.io.File", "System.out", "System.err");
        }
    }
}
