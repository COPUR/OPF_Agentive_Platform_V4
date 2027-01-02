package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentStatus;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "consents")
public class ConsentDocument {

    @Id
    private String consentId;

    private Set<String> scopes;

    @Indexed
    private String status;

    private Instant createdAt;

    @Indexed
    private Instant expiresAt;

    private Instant authorisedAt;
    private Instant revokedAt;
    private long version;

    public ConsentDocument() {
    }

    public ConsentDocument(
            String consentId,
            Set<String> scopes,
            String status,
            Instant createdAt,
            Instant expiresAt,
            Instant authorisedAt,
            Instant revokedAt
    ) {
        this(consentId, scopes, status, createdAt, expiresAt, authorisedAt, revokedAt, 0L);
    }

    public ConsentDocument(
            String consentId,
            Set<String> scopes,
            String status,
            Instant createdAt,
            Instant expiresAt,
            Instant authorisedAt,
            Instant revokedAt,
            long version
    ) {
        this.consentId = consentId;
        this.scopes = scopes == null ? new LinkedHashSet<>() : new LinkedHashSet<>(scopes);
        this.status = status;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.authorisedAt = authorisedAt;
        this.revokedAt = revokedAt;
        this.version = version;
    }

    public static ConsentDocument fromDomain(Consent consent) {
        return new ConsentDocument(
                consent.consentId(),
                consent.scope().values(),
                consent.status().name(),
                consent.createdAt(),
                consent.expiresAt(),
                consent.authorisedAt(),
                consent.revokedAt(),
                consent.version()
        );
    }

    public Consent toDomain() {
        return new Consent(
                consentId,
                new ConsentScope(scopes),
                ConsentStatus.valueOf(status),
                createdAt,
                expiresAt,
                authorisedAt,
                revokedAt,
                version
        );
    }

    public String getConsentId() {
        return consentId;
    }

    public void setConsentId(String consentId) {
        this.consentId = consentId;
    }

    public Set<String> getScopes() {
        return scopes;
    }

    public void setScopes(Set<String> scopes) {
        this.scopes = scopes;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getAuthorisedAt() {
        return authorisedAt;
    }

    public void setAuthorisedAt(Instant authorisedAt) {
        this.authorisedAt = authorisedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }
}
