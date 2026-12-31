package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.OzoneEndpointGroup;
import com.xbank.opf.party.domain.model.OzoneServiceLevelPolicy;
import com.xbank.opf.party.domain.model.OzoneSloEvaluationReport;
import com.xbank.opf.party.domain.model.OzoneSloException;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.OzoneTrafficSource;
import com.xbank.opf.party.domain.model.ReleaseRolloutControlRecord;
import com.xbank.opf.party.domain.model.RolloutStageState;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryOzoneSloMonitoringAdapter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-75")})
class OzoneServiceLevelMonitorServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-31T15:30:00Z");

    @Test
    void classifiesOzoneEndpointsExcludesClient4xxFromDowntimeAndHandlesStagedRolloutTransitions() {
        InMemoryOzoneSloMonitoringAdapter adapter = new InMemoryOzoneSloMonitoringAdapter();
        OzoneServiceLevelMonitorService service = new OzoneServiceLevelMonitorService(
                adapter,
                OzoneServiceLevelPolicy.defaultUaeOpenFinanceV21(),
                1000,
                100,
                true,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );

        // Staged rollout progression: STABLE_IDLE -> STAGE_1_PCT -> STAGE_10_PCT -> STAGE_100_PCT -> STABLE_IDLE
        ReleaseRolloutControlRecord s1 = service.transitionReleaseStage("k-1", "rel-1", RolloutStageState.STAGE_1_PCT);
        assertThat(s1.stage()).isEqualTo(RolloutStageState.STAGE_1_PCT);
        assertThat(s1.featureFlagEnabled()).isTrue();
        // Idempotent stage transition replay
        assertThat(service.transitionReleaseStage("k-1", "rel-1", RolloutStageState.STAGE_1_PCT)).isEqualTo(s1);

        // Illegal jump STAGE_1_PCT -> STAGE_100_PCT fails closed
        assertThatThrownBy(() -> service.transitionReleaseStage("k-bad", "rel-1", RolloutStageState.STAGE_100_PCT))
                .isInstanceOf(OzoneSloException.class)
                .extracting("httpStatus")
                .isEqualTo(400);

        service.transitionReleaseStage("k-2", "rel-1", RolloutStageState.STAGE_10_PCT);
        service.transitionReleaseStage("k-3", "rel-1", RolloutStageState.STAGE_100_PCT);
        ReleaseRolloutControlRecord completed = service.transitionReleaseStage("k-4", "rel-1", RolloutStageState.STABLE_IDLE);
        assertThat(completed.stage()).isEqualTo(RolloutStageState.STABLE_IDLE);

        // Record samples across all 5 OzoneEndpointGroup categories, including a 400 client error (still available!)
        service.recordTrafficSample(new OzoneTrafficSample("s-1", "GET /hello-mtls", OzoneTrafficSource.SYNTHETIC, 200, 40L, true, null, FIXED_TIME));
        service.recordTrafficSample(new OzoneTrafficSample("s-2", "GET /open-banking/v3.1/aisp/accounts", OzoneTrafficSource.LIVE, 400, 55L, true, null, FIXED_TIME));
        service.recordTrafficSample(new OzoneTrafficSample("s-3", "POST /open-banking/v3.1/pisp/payments", OzoneTrafficSource.LIVE, 201, 110L, true, null, FIXED_TIME));
        service.recordTrafficSample(new OzoneTrafficSample("s-4", "POST /consent/event", OzoneTrafficSource.SYNTHETIC, 200, 80L, true, null, FIXED_TIME));
        service.recordTrafficSample(new OzoneTrafficSample("s-5", "POST /open-banking/v3.1/fx/quotes", OzoneTrafficSource.LIVE, 200, 130L, true, null, FIXED_TIME));

        OzoneSloEvaluationReport report = service.evaluateServiceLevels(Optional.empty());
        assertThat(report.overallCompliant()).isTrue();
        assertThat(report.overallAvailabilityPct()).isEqualTo(100.0);
        assertThat(report.overallErrorRatePct()).isEqualTo(0.0);
        assertThat(report.endpointSummaries())
                .extracting(e -> e.endpointGroup())
                .containsExactlyInAnyOrder(
                        OzoneEndpointGroup.CONNECTIVITY,
                        OzoneEndpointGroup.ACCOUNTS_AISP,
                        OzoneEndpointGroup.PAYMENTS_PISP_VRP,
                        OzoneEndpointGroup.CONSENT_AND_EVENTS,
                        OzoneEndpointGroup.VALUE_ADDED
                );
    }

    @Test
    void breachWhileIdleRaisesAlertWithoutRollbackAndEnforcesCapacityBoundsAndKillSwitch() {
        InMemoryOzoneSloMonitoringAdapter adapter = new InMemoryOzoneSloMonitoringAdapter();
        OzoneServiceLevelMonitorService disabled = new OzoneServiceLevelMonitorService(
                adapter, OzoneServiceLevelPolicy.defaultUaeOpenFinanceV21(), 2, 1, false, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        OzoneTrafficSample sample = new OzoneTrafficSample(
                "s-idle-1", "GET /hello", OzoneTrafficSource.SYNTHETIC, 503, 900L, false, null, FIXED_TIME);

        assertThatThrownBy(() -> disabled.recordTrafficSample(sample))
                .isInstanceOf(OzoneSloException.class)
                .extracting("httpStatus")
                .isEqualTo(503);

        assertThatThrownBy(() -> disabled.evaluateServiceLevels(Optional.empty()))
                .isInstanceOf(OzoneSloException.class)
                .extracting("httpStatus")
                .isEqualTo(503);

        OzoneServiceLevelMonitorService bounded = new OzoneServiceLevelMonitorService(
                adapter, OzoneServiceLevelPolicy.defaultUaeOpenFinanceV21(), 2, 1, true, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        bounded.recordTrafficSample(sample);
        bounded.recordTrafficSample(new OzoneTrafficSample(
                "s-idle-2", "GET /hello", OzoneTrafficSource.LIVE, 200, 100L, true, null, FIXED_TIME));

        // Sample capacity bound = 2
        assertThatThrownBy(() -> bounded.recordTrafficSample(new OzoneTrafficSample(
                "s-idle-3", "GET /hello", OzoneTrafficSource.LIVE, 200, 100L, true, null, FIXED_TIME)))
                .isInstanceOf(OzoneSloException.class)
                .extracting("httpStatus")
                .isEqualTo(422);

        // Breach while STABLE_IDLE -> alert raised, automaticRollbackTriggered = false
        OzoneSloEvaluationReport report = bounded.evaluateServiceLevels(Optional.of("idle-breach-1"));
        assertThat(report.overallCompliant()).isFalse();
        assertThat(report.alertsRaised()).hasSize(1);
        assertThat(report.alertsRaised().get(0).automaticRollbackTriggered()).isFalse();
        assertThat(report.rolloutState().stage()).isEqualTo(RolloutStageState.STABLE_IDLE);

        // Domain validation guards
        assertThatThrownBy(() -> new OzoneServiceLevelPolicy(0.0, 750L, 0.5, 99.9)).isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneServiceLevelPolicy(99.5, 0L, 0.5, 99.9)).isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneServiceLevelPolicy(99.5, 750L, -1.0, 99.9)).isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneServiceLevelPolicy(99.5, 750L, 0.5, 101.0)).isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneTrafficSample("", "GET /hello", OzoneTrafficSource.LIVE, 200, 10L, true, null, FIXED_TIME))
                .isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneTrafficSample("id", "GET /hello", null, 200, 10L, true, null, FIXED_TIME))
                .isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneTrafficSample("id", "GET /hello", OzoneTrafficSource.LIVE, 99, 10L, true, null, FIXED_TIME))
                .isInstanceOf(OzoneSloException.class);
        assertThatThrownBy(() -> new OzoneTrafficSample("id", "GET /hello", OzoneTrafficSource.LIVE, 200, 10L, true, null, null))
                .isInstanceOf(OzoneSloException.class);
    }
}
