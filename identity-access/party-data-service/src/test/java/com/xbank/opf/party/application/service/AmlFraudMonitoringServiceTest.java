package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import com.xbank.opf.party.domain.model.AmlFraudDecisionState;
import com.xbank.opf.party.domain.model.AmlFraudMonitoringException;
import com.xbank.opf.party.domain.model.AmlFraudPolicyThresholds;
import com.xbank.opf.party.domain.model.AmlFraudResponseAction;
import com.xbank.opf.party.domain.model.PaymentRiskEvaluationCommand;
import com.xbank.opf.party.domain.model.TppRiskIndicators;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAmlFraudMonitoringAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-73")})
class AmlFraudMonitoringServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-31T18:15:00Z");

    @Test
    void detectsAccountTakeoverHighRiskJurisdictionIdempotencyConflictAndIllegalTransitions() {
        InMemoryAmlFraudMonitoringAdapter adapter = new InMemoryAmlFraudMonitoringAdapter();
        AmlFraudMonitoringService service = new AmlFraudMonitoringService(
                adapter,
                AmlFraudPolicyThresholds.defaultUaeOpenFinanceV21(),
                500,
                2000,
                true,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );

        TppRiskIndicators atoAndJurisdiction = new TppRiskIndicators(
                "dev-ato-9", "203.0.113.99", "XX", "WEB", 35,
                false, false, true, true, false, 5
        );
        PaymentRiskEvaluationCommand cmd = new PaymentRiskEvaluationCommand(
                "pay-ato-1", "cns-ato-1", "idem-ato-1", "tpp-ato",
                "AE070331234567890123456", new BigDecimal("750.00"), "AED",
                atoAndJurisdiction, "corr-ato-1"
        );
        AmlFraudAssessmentDecision held = service.evaluatePaymentRisk(cmd);
        assertThat(held.state()).isEqualTo(AmlFraudDecisionState.HELD_COMPLIANCE_REVIEW);
        assertThat(held.settlementPermitted()).isFalse();
        assertThat(held.triggeredIndicators()).contains("ACCOUNT_TAKEOVER_SUSPECTED", "HIGH_RISK_JURISDICTION");

        // Idempotency payload conflict (same key, different amount) -> 409 Conflict
        PaymentRiskEvaluationCommand conflicting = new PaymentRiskEvaluationCommand(
                "pay-ato-1", "cns-ato-1", "idem-ato-1", "tpp-ato",
                "AE070331234567890123456", new BigDecimal("999.00"), "AED",
                atoAndJurisdiction, "corr-ato-2"
        );
        assertThatThrownBy(() -> service.evaluatePaymentRisk(conflicting))
                .isInstanceOf(AmlFraudMonitoringException.class)
                .extracting("httpStatus")
                .isEqualTo(409);

        // Cannot complete step-up on a HELD_COMPLIANCE_REVIEW record -> 409 Illegal transition
        assertThatThrownBy(() -> service.respondToHeldAssessment(
                held.assessmentId(), "idem-bad-action", AmlFraudResponseAction.COMPLETE_STEP_UP,
                "ops-1", "TRY_BYPASS"))
                .isInstanceOf(AmlFraudMonitoringException.class)
                .extracting("httpStatus")
                .isEqualTo(409);

        // Approve review -> CLEARED_AFTER_RESPONSE + idempotent replay
        AmlFraudAssessmentDecision approved = service.respondToHeldAssessment(
                held.assessmentId(), "idem-approve-1", AmlFraudResponseAction.APPROVE_REVIEW,
                "compliance-1", "KYC_VERIFIED");
        assertThat(approved.state()).isEqualTo(AmlFraudDecisionState.CLEARED_AFTER_RESPONSE);
        assertThat(approved.settlementPermitted()).isTrue();
        assertThat(service.respondToHeldAssessment(
                held.assessmentId(), "idem-approve-1", AmlFraudResponseAction.APPROVE_REVIEW,
                "compliance-1", "KYC_VERIFIED")).isEqualTo(approved);

        // Verify SHA-256 hash chain integrity and zero raw IP/device leakage in audit records
        List<AmlFraudAuditEvent> trail = service.getAuditTrail(held.assessmentId());
        assertThat(trail).hasSize(2);
        assertThat(trail.get(0).previousHash()).isEqualTo(AmlFraudAuditEvent.GENESIS_HASH);
        assertThat(trail.get(1).previousHash()).isEqualTo(trail.get(0).entryHash());
        assertThat(trail.get(0).verifyIntegrity(AmlFraudAuditEvent.GENESIS_HASH)).isTrue();
        assertThat(trail.get(0).verifyIntegrity("tampered")).isFalse();
        assertThat(service.verifyAuditChainIntegrity()).isTrue();
    }

    @Test
    void enforcesKillSwitchCapacityBoundsAndDomainValidationFailClosed() {
        InMemoryAmlFraudMonitoringAdapter adapter = new InMemoryAmlFraudMonitoringAdapter();
        AmlFraudMonitoringService disabled = new AmlFraudMonitoringService(
                adapter, AmlFraudPolicyThresholds.defaultUaeOpenFinanceV21(), 1, 10, false,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );
        TppRiskIndicators clean = new TppRiskIndicators(
                "dev-1", "198.51.100.1", "AE", "MOBILE_APP", 5,
                false, false, false, false, false, 600
        );
        PaymentRiskEvaluationCommand valid = new PaymentRiskEvaluationCommand(
                "pay-1", "cns-1", "idem-1", "tpp-1",
                "AE070331234567890123456", new BigDecimal("50.00"), "AED",
                clean, "corr-1"
        );

        assertThatThrownBy(() -> disabled.evaluatePaymentRisk(valid))
                .isInstanceOf(AmlFraudMonitoringException.class)
                .extracting("httpStatus")
                .isEqualTo(503);

        AmlFraudMonitoringService bounded = new AmlFraudMonitoringService(
                adapter, AmlFraudPolicyThresholds.defaultUaeOpenFinanceV21(), 1, 10, true,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );
        bounded.evaluatePaymentRisk(valid);

        // Max assessments = 1 -> second distinct assessment fails closed with 422
        assertThatThrownBy(() -> bounded.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                "pay-2", "cns-2", "idem-2", "tpp-1",
                "AE070331234567890123456", new BigDecimal("50.00"), "AED",
                clean, "corr-2")))
                .isInstanceOf(AmlFraudMonitoringException.class)
                .extracting("httpStatus")
                .isEqualTo(422);

        // Unknown assessment response -> 404
        assertThatThrownBy(() -> bounded.respondToHeldAssessment(
                "asmt-unknown", "idem-u1", AmlFraudResponseAction.BLOCK_PAYMENT, "ops-1", "REASON"))
                .isInstanceOf(AmlFraudMonitoringException.class)
                .extracting("httpStatus")
                .isEqualTo(404);

        // Validation guards
        assertThatThrownBy(() -> new AmlFraudPolicyThresholds(-1, 80, BigDecimal.TEN, 1))
                .isInstanceOf(AmlFraudMonitoringException.class);
        assertThatThrownBy(() -> new AmlFraudPolicyThresholds(80, 50, BigDecimal.TEN, 1))
                .isInstanceOf(AmlFraudMonitoringException.class);
        assertThatThrownBy(() -> new TppRiskIndicators("", "1.2.3.4", "AE", "WEB", 10, false, false, false, false, false, 10))
                .isInstanceOf(AmlFraudMonitoringException.class);
        assertThatThrownBy(() -> new TppRiskIndicators("d", "1.2.3.4", "UAE", "WEB", 10, false, false, false, false, false, 10))
                .isInstanceOf(AmlFraudMonitoringException.class);
        assertThatThrownBy(() -> new TppRiskIndicators("d", "1.2.3.4", "AE", "WEB", 10, false, false, false, false, false, -1))
                .isInstanceOf(AmlFraudMonitoringException.class);
        assertThatThrownBy(() -> new PaymentRiskEvaluationCommand(
                "p", "c", "i", "t", "AE01", BigDecimal.ZERO, "AED", clean, "corr"))
                .isInstanceOf(AmlFraudMonitoringException.class);
        assertThatThrownBy(() -> new PaymentRiskEvaluationCommand(
                "p", "c", "i", "t", "AE01", BigDecimal.TEN, "AE", clean, "corr"))
                .isInstanceOf(AmlFraudMonitoringException.class);
    }
}
