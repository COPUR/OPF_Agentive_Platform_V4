package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.TppAdmissionStatus;
import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.model.TppAuditEvent;
import com.xbank.opf.party.domain.model.TppEvidence;
import com.xbank.opf.party.domain.model.TppReviewerDecision;
import com.xbank.opf.party.domain.model.TppRiskRating;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "tppApplications")
public class TppApplicationDocument {

    @Id
    private String applicationId;

    @Indexed
    private String tppName;

    private Set<String> requestedScopes;
    private double riskScore;

    @Indexed
    private String riskRating;

    @Indexed
    private String status;

    private String reviewerDecision;
    private String reviewer;
    private List<EvidenceItem> evidence;
    private List<AuditEventItem> auditTrail;
    private Instant submittedAt;
    private Instant decidedAt;
    private Instant provisionedAt;
    private String idpProvider;

    @Indexed(sparse = true)
    private String clientId;

    public TppApplicationDocument() {
    }

    public static TppApplicationDocument fromDomain(TppApplication app) {
        TppApplicationDocument doc = new TppApplicationDocument();
        doc.setApplicationId(app.applicationId());
        doc.setTppName(app.tppName());
        doc.setRequestedScopes(new LinkedHashSet<>(app.requestedScope().values()));
        doc.setRiskScore(app.riskScore());
        doc.setRiskRating(app.riskRating().name());
        doc.setStatus(app.status().name());
        doc.setReviewerDecision(app.reviewerDecision().name());
        doc.setReviewer(app.reviewer());
        doc.setEvidence(app.evidence().stream()
                .map(e -> new EvidenceItem(e.evidenceType(), e.reference(), e.capturedAt()))
                .toList());
        doc.setAuditTrail(app.auditTrail().stream()
                .map(a -> new AuditEventItem(a.eventType(), a.actor(), a.note(), a.occurredAt()))
                .toList());
        doc.setSubmittedAt(app.submittedAt());
        doc.setDecidedAt(app.decidedAt());
        doc.setProvisionedAt(app.provisionedAt());
        doc.setIdpProvider(app.idpProvider());
        doc.setClientId(app.clientId());
        return doc;
    }

    public TppApplication toDomain() {
        List<TppEvidence> domainEvidence = evidence == null
                ? List.of()
                : evidence.stream()
                .map(e -> new TppEvidence(e.getEvidenceType(), e.getReference(), e.getCapturedAt()))
                .toList();
        List<TppAuditEvent> domainAudit = auditTrail == null
                ? List.of()
                : auditTrail.stream()
                .map(a -> new TppAuditEvent(a.getEventType(), a.getActor(), a.getNote(), a.getOccurredAt()))
                .toList();
        return new TppApplication(
                applicationId,
                tppName,
                new ConsentScope(requestedScopes),
                riskScore,
                TppRiskRating.valueOf(riskRating),
                TppAdmissionStatus.valueOf(status),
                TppReviewerDecision.valueOf(reviewerDecision),
                reviewer,
                domainEvidence,
                domainAudit,
                submittedAt,
                decidedAt,
                provisionedAt,
                idpProvider,
                clientId
        );
    }

    public String getApplicationId() {
        return applicationId;
    }

    public void setApplicationId(String applicationId) {
        this.applicationId = applicationId;
    }

    public String getTppName() {
        return tppName;
    }

    public void setTppName(String tppName) {
        this.tppName = tppName;
    }

    public Set<String> getRequestedScopes() {
        return requestedScopes;
    }

    public void setRequestedScopes(Set<String> requestedScopes) {
        this.requestedScopes = requestedScopes;
    }

    public double getRiskScore() {
        return riskScore;
    }

    public void setRiskScore(double riskScore) {
        this.riskScore = riskScore;
    }

    public String getRiskRating() {
        return riskRating;
    }

    public void setRiskRating(String riskRating) {
        this.riskRating = riskRating;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReviewerDecision() {
        return reviewerDecision;
    }

    public void setReviewerDecision(String reviewerDecision) {
        this.reviewerDecision = reviewerDecision;
    }

    public String getReviewer() {
        return reviewer;
    }

    public void setReviewer(String reviewer) {
        this.reviewer = reviewer;
    }

    public List<EvidenceItem> getEvidence() {
        return evidence;
    }

    public void setEvidence(List<EvidenceItem> evidence) {
        this.evidence = evidence == null ? new ArrayList<>() : new ArrayList<>(evidence);
    }

    public List<AuditEventItem> getAuditTrail() {
        return auditTrail;
    }

    public void setAuditTrail(List<AuditEventItem> auditTrail) {
        this.auditTrail = auditTrail == null ? new ArrayList<>() : new ArrayList<>(auditTrail);
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }

    public Instant getProvisionedAt() {
        return provisionedAt;
    }

    public void setProvisionedAt(Instant provisionedAt) {
        this.provisionedAt = provisionedAt;
    }

    public String getIdpProvider() {
        return idpProvider;
    }

    public void setIdpProvider(String idpProvider) {
        this.idpProvider = idpProvider;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public static class EvidenceItem {
        private String evidenceType;
        private String reference;
        private Instant capturedAt;

        public EvidenceItem() {
        }

        public EvidenceItem(String evidenceType, String reference, Instant capturedAt) {
            this.evidenceType = evidenceType;
            this.reference = reference;
            this.capturedAt = capturedAt;
        }

        public String getEvidenceType() {
            return evidenceType;
        }

        public void setEvidenceType(String evidenceType) {
            this.evidenceType = evidenceType;
        }

        public String getReference() {
            return reference;
        }

        public void setReference(String reference) {
            this.reference = reference;
        }

        public Instant getCapturedAt() {
            return capturedAt;
        }

        public void setCapturedAt(Instant capturedAt) {
            this.capturedAt = capturedAt;
        }
    }

    public static class AuditEventItem {
        private String eventType;
        private String actor;
        private String note;
        private Instant occurredAt;

        public AuditEventItem() {
        }

        public AuditEventItem(String eventType, String actor, String note, Instant occurredAt) {
            this.eventType = eventType;
            this.actor = actor;
            this.note = note;
            this.occurredAt = occurredAt;
        }

        public String getEventType() {
            return eventType;
        }

        public void setEventType(String eventType) {
            this.eventType = eventType;
        }

        public String getActor() {
            return actor;
        }

        public void setActor(String actor) {
            this.actor = actor;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public Instant getOccurredAt() {
            return occurredAt;
        }

        public void setOccurredAt(Instant occurredAt) {
            this.occurredAt = occurredAt;
        }
    }
}
