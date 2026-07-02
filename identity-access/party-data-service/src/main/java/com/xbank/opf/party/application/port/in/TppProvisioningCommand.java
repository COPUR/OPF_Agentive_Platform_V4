package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.TppReviewerDecision;
import java.util.List;

public record TppProvisioningCommand(
        String tppName,
        String requestedScopes,
        Double riskScore,
        String reviewer,
        String reviewerDecision,
        List<EvidenceItem> evidence
) {
    public TppProvisioningCommand {
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
    }

    public double normalizedRiskScore() {
        if (riskScore == null) {
            return 0.0d;
        }
        if (riskScore < 0.0d || riskScore > 100.0d) {
            throw new IllegalArgumentException("riskScore must be between 0 and 100");
        }
        return riskScore;
    }

    public TppReviewerDecision parsedReviewerDecision() {
        return TppReviewerDecision.parse(reviewerDecision);
    }

    public record EvidenceItem(String evidenceType, String reference) {
    }
}
