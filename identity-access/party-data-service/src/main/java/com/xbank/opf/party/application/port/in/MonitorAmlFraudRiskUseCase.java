package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import com.xbank.opf.party.domain.model.AmlFraudResponseAction;
import com.xbank.opf.party.domain.model.PaymentRiskEvaluationCommand;
import java.util.List;

/**
 * Inbound port for OPF-73 UAE Open Finance v2.1 AML/fraud TPP risk indicator evaluation and real-time monitoring hooks.
 */
public interface MonitorAmlFraudRiskUseCase {

    AmlFraudAssessmentDecision evaluatePaymentRisk(PaymentRiskEvaluationCommand command);

    AmlFraudAssessmentDecision respondToHeldAssessment(
            String assessmentId,
            String idempotencyKey,
            AmlFraudResponseAction action,
            String operatorActor,
            String reason
    );

    List<AmlFraudAuditEvent> getAuditTrail(String assessmentId);

    boolean verifyAuditChainIntegrity();
}
