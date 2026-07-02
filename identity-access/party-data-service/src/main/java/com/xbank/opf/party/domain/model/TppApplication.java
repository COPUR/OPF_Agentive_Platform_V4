package com.xbank.opf.party.domain.model;

import com.xbank.opf.party.domain.port.out.IdpClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record TppApplication(
        String applicationId,
        String tppName,
        ConsentScope requestedScope,
        double riskScore,
        TppRiskRating riskRating,
        TppAdmissionStatus status,
        TppReviewerDecision reviewerDecision,
        String reviewer,
        List<TppEvidence> evidence,
        List<TppAuditEvent> auditTrail,
        Instant submittedAt,
        Instant decidedAt,
        Instant provisionedAt,
        String idpProvider,
        String clientId
) {
    public TppApplication {
        if (applicationId == null || applicationId.isBlank()) {
            throw new TppAdmissionException("TPP application id is required");
        }
        if (tppName == null || tppName.isBlank()) {
            throw new TppAdmissionException("TPP name is required");
        }
        Objects.requireNonNull(requestedScope, "Requested scope is required");
        Objects.requireNonNull(riskRating, "Risk rating is required");
        Objects.requireNonNull(status, "Admission status is required");
        Objects.requireNonNull(reviewerDecision, "Reviewer decision is required");
        Objects.requireNonNull(submittedAt, "Submission time is required");
        tppName = tppName.trim();
        reviewer = reviewer == null ? "" : reviewer.trim();
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        auditTrail = auditTrail == null ? List.of() : List.copyOf(auditTrail);
    }

    public static TppApplication submit(
            String applicationId,
            String tppName,
            ConsentScope requestedScope,
            double riskScore,
            TppReviewerDecision reviewerDecision,
            String reviewer,
            List<TppEvidence> evidence,
            Instant now
    ) {
        TppRiskRating riskRating = TppRiskRating.fromScore(riskScore);
        TppReviewerDecision effectiveDecision = reviewerDecision == null
                ? TppReviewerDecision.NOT_REQUIRED
                : reviewerDecision;
        if (effectiveDecision.requiresReviewer() && (reviewer == null || reviewer.isBlank())) {
            throw new TppAdmissionException("Reviewer is required when a reviewer decision is supplied");
        }

        List<TppAuditEvent> auditTrail = new ArrayList<>();
        auditTrail.add(TppAuditEvent.of("ADMISSION_SUBMITTED", "system", "TPP admission submitted", now));
        auditTrail.add(TppAuditEvent.of(
                "RISK_EVALUATED",
                "risk-engine",
                "Risk rating " + riskRating + " from score " + riskScore,
                now
        ));
        if (evidence != null && !evidence.isEmpty()) {
            auditTrail.add(TppAuditEvent.of(
                    "EVIDENCE_CAPTURED",
                    "system",
                    evidence.size() + " evidence item(s) captured",
                    now
            ));
        }

        TppAdmissionStatus status = decideStatus(riskRating, effectiveDecision);
        if (effectiveDecision != TppReviewerDecision.NOT_REQUIRED) {
            auditTrail.add(TppAuditEvent.of(
                    "REVIEWER_" + effectiveDecision.name(),
                    reviewer,
                    "Reviewer decision recorded",
                    now
            ));
        }
        auditTrail.add(TppAuditEvent.of(
                "ADMISSION_" + status.name(),
                effectiveDecision.requiresReviewer() ? reviewer : "system",
                "Admission decision set to " + status.name(),
                now
        ));

        return new TppApplication(
                applicationId,
                tppName,
                requestedScope,
                riskScore,
                riskRating,
                status,
                effectiveDecision,
                reviewer,
                evidence,
                auditTrail,
                now,
                status == TppAdmissionStatus.APPROVED || status == TppAdmissionStatus.REJECTED ? now : null,
                null,
                null,
                null
        );
    }

    public TppApplication provision(IdpClient client, Instant now) {
        Objects.requireNonNull(client, "Provisioned IdP client is required");
        if (status != TppAdmissionStatus.APPROVED) {
            throw new TppAdmissionException("Only approved TPP applications can be provisioned");
        }
        List<TppAuditEvent> updatedAuditTrail = new ArrayList<>(auditTrail);
        updatedAuditTrail.add(TppAuditEvent.of(
                "IDP_CLIENT_PROVISIONED",
                client.provider(),
                "IdP client " + client.clientId() + " provisioned",
                now
        ));
        return new TppApplication(
                applicationId,
                tppName,
                requestedScope,
                riskScore,
                riskRating,
                TppAdmissionStatus.PROVISIONED,
                reviewerDecision,
                reviewer,
                evidence,
                updatedAuditTrail,
                submittedAt,
                decidedAt,
                now,
                client.provider(),
                client.clientId()
        );
    }

    private static TppAdmissionStatus decideStatus(
            TppRiskRating riskRating,
            TppReviewerDecision reviewerDecision
    ) {
        if (reviewerDecision == TppReviewerDecision.REJECTED) {
            return TppAdmissionStatus.REJECTED;
        }
        if (reviewerDecision == TppReviewerDecision.REQUEST_CHANGES) {
            return TppAdmissionStatus.REQUIRES_REVIEW;
        }
        if (riskRating == TppRiskRating.HIGH && reviewerDecision != TppReviewerDecision.APPROVED) {
            return TppAdmissionStatus.REQUIRES_REVIEW;
        }
        return TppAdmissionStatus.APPROVED;
    }
}
