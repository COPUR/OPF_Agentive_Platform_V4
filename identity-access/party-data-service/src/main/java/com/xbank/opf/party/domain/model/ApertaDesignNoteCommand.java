package com.xbank.opf.party.domain.model;

import java.util.List;
import java.util.Set;

/**
 * Command payload for registering an idempotent Project Aperta cross-border Open Finance
 * interoperability design note (OPF-77).
 */
public record ApertaDesignNoteCommand(
        String idempotencyKey,
        String cardId,
        String title,
        String sourcePublicationUrl,
        Set<String> participatingJurisdictions,
        List<ApertaExtensionMapping> mappings,
        String authorRole,
        String interactionId
) {
}
