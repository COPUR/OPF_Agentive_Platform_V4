package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Payment hot-path command carrying TPP-supplied AML and fraud risk indicators for real-time evaluation.
 */
public record PaymentRiskEvaluationCommand(
        String paymentId,
        String consentId,
        String idempotencyKey,
        String tppId,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        TppRiskIndicators riskIndicators,
        String interactionId
) {

    public PaymentRiskEvaluationCommand {
        paymentId = requireText("paymentId", paymentId);
        consentId = requireText("consentId", consentId);
        idempotencyKey = requireText("idempotencyKey", idempotencyKey);
        tppId = requireText("tppId", tppId);
        creditorAccount = requireText("creditorAccount", creditorAccount);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RISK_INDICATORS", "amount must be > 0");
        }
        String normCurrency = requireText("currency", currency).toUpperCase(Locale.ROOT);
        if (normCurrency.length() != 3) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RISK_INDICATORS", "currency must be a 3-letter ISO code");
        }
        currency = normCurrency;
        if (riskIndicators == null) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RISK_INDICATORS", "riskIndicators are required");
        }
        interactionId = (interactionId == null || interactionId.isBlank()) ? "corr-none" : interactionId.trim();
    }

    public String payloadFingerprint() {
        String canonical = paymentId
                + "|" + consentId
                + "|" + tppId
                + "|" + creditorAccount
                + "|" + amount.stripTrailingZeros().toPlainString()
                + "|" + currency
                + "|" + riskIndicators.deviceFingerprint()
                + "|" + riskIndicators.psuIpAddress()
                + "|" + riskIndicators.geoLocationCountry()
                + "|" + riskIndicators.channel()
                + "|" + riskIndicators.tppRiskScore()
                + "|" + riskIndicators.velocityAnomaly()
                + "|" + riskIndicators.newBeneficiary()
                + "|" + riskIndicators.highRiskJurisdiction()
                + "|" + riskIndicators.accountTakeoverSuspected()
                + "|" + riskIndicators.sanctionsWatchlistHit()
                + "|" + riskIndicators.customerSessionAgeSeconds();
        return AmlFraudAuditEvent.sha256Hex(canonical);
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw AmlFraudMonitoringException.badRequest("INVALID_RISK_INDICATORS", field + " must not be blank");
        }
        return value.trim();
    }
}
