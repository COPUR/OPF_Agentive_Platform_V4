package com.xbank.opf.party.infrastructure.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.AmlFraudMonitoringService;
import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudDecisionState;
import com.xbank.opf.party.domain.model.AmlFraudPolicyThresholds;
import com.xbank.opf.party.domain.model.PaymentRiskEvaluationCommand;
import com.xbank.opf.party.domain.model.TppRiskIndicators;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAmlFraudMonitoringAdapter;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-73")})
class AmlFraudMonitoringIoBudgetTest {

    @Test
    void paymentHotPathRiskEvaluationHoldsPerEndpointIoBudgetUnderLoad() {
        InMemoryAmlFraudMonitoringAdapter adapter = new InMemoryAmlFraudMonitoringAdapter();
        AmlFraudMonitoringService service = new AmlFraudMonitoringService(
                adapter,
                AmlFraudPolicyThresholds.defaultUaeOpenFinanceV21(),
                5000,
                10000,
                true,
                Clock.fixed(Instant.parse("2026-12-31T18:00:00Z"), ZoneOffset.UTC)
        );

        long startNanos = System.nanoTime();
        int heldCount = 0;
        for (int i = 0; i < 500; i++) {
            boolean highRisk = (i % 5 == 0);
            TppRiskIndicators indicators = new TppRiskIndicators(
                    "dev-load-" + (i % 25),
                    "198.51.100." + (i % 200),
                    "AE",
                    "MOBILE_APP",
                    highRisk ? 60 : 15,
                    highRisk,
                    false,
                    false,
                    false,
                    false,
                    180
            );
            AmlFraudAssessmentDecision decision = service.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                    "pay-load-" + i,
                    "cns-load-" + i,
                    "idem-load-" + i,
                    "tpp-load-" + (i % 10),
                    "AE070331234567890123456",
                    new BigDecimal("250.00"),
                    "AED",
                    indicators,
                    "corr-load-" + i
            ));
            assertThat(decision.hotPathIoOps()).isLessThanOrEqualTo(1);
            if (!decision.settlementPermitted()) {
                assertThat(decision.state()).isIn(
                        AmlFraudDecisionState.HELD_STEP_UP_AUTH,
                        AmlFraudDecisionState.HELD_COMPLIANCE_REVIEW
                );
                heldCount++;
            }
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        // Per-endpoint I/O budget: <= 1 atomic storage operation per evaluation, zero N+1, latency <= 400 ms for 500 calls
        assertThat(adapter.totalHotPathStorageOps()).isEqualTo(500L);
        assertThat(heldCount).isEqualTo(100);
        assertThat(service.verifyAuditChainIntegrity()).isTrue();
        assertThat(elapsedMs).isLessThanOrEqualTo(400L);
    }

    @Test
    void amlFraudSliceContainsNoFilesystemScansOrRawConsoleCalls() throws IOException {
        Path svc = Path.of("src/main/java/com/xbank/opf/party/application/service/AmlFraudMonitoringService.java");
        Path adapter = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryAmlFraudMonitoringAdapter.java");
        Path ctrl = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/AmlFraudMonitoringController.java");
        for (Path p : new Path[]{svc, adapter, ctrl}) {
            String src = Files.readString(p);
            assertThat(src).doesNotContain("Files.walk", "Files.list", "java.io.File", "System.out", "System.err");
        }
    }
}
