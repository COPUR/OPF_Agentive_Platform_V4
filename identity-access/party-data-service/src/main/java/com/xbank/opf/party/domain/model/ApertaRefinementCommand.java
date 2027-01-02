package com.xbank.opf.party.domain.model;

/**
 * Command payload for evaluating card refinement readiness against the Project Aperta
 * "no public technical specification -> no implementation started" governance gate (OPF-77).
 */
public record ApertaRefinementCommand(
        String idempotencyKey,
        String cardId,
        boolean requestImplementationStart,
        String publicSpecificationUri,
        String publicSpecificationSha256,
        String actorRole,
        String interactionId
) {
}
