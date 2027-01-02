package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable Project Aperta cross-border Open Finance interoperability design note Control Record (OPF-77).
 */
public record ApertaDesignNote(
        String noteId,
        String idempotencyKey,
        String payloadFingerprint,
        String cardId,
        String title,
        String sourcePublicationUrl,
        ApertaSpecificationStatus specificationStatus,
        boolean implementationAuthorized,
        boolean idempotentReplay,
        Set<String> participatingJurisdictions,
        List<ApertaExtensionMapping> mappings,
        String authorRole,
        String auditHash,
        Instant recordedAt
) {
    public ApertaDesignNote {
        Objects.requireNonNull(noteId, "noteId must not be null");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint must not be null");
        Objects.requireNonNull(cardId, "cardId must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(sourcePublicationUrl, "sourcePublicationUrl must not be null");
        Objects.requireNonNull(specificationStatus, "specificationStatus must not be null");
        participatingJurisdictions = participatingJurisdictions == null
                ? Set.of()
                : Set.copyOf(participatingJurisdictions);
        mappings = mappings == null ? List.of() : List.copyOf(mappings);
        Objects.requireNonNull(auditHash, "auditHash must not be null");
        Objects.requireNonNull(recordedAt, "recordedAt must not be null");
    }

    public ApertaDesignNote asReplay() {
        return new ApertaDesignNote(
                noteId,
                idempotencyKey,
                payloadFingerprint,
                cardId,
                title,
                sourcePublicationUrl,
                specificationStatus,
                implementationAuthorized,
                true,
                participatingJurisdictions,
                mappings,
                authorRole,
                auditHash,
                recordedAt
        );
    }
}
