package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageApertaInteroperabilityRoadmapUseCase;
import com.xbank.opf.party.domain.model.ApertaDesignNote;
import com.xbank.opf.party.domain.model.ApertaDesignNoteCommand;
import com.xbank.opf.party.domain.model.ApertaExtensionDimension;
import com.xbank.opf.party.domain.model.ApertaExtensionMapping;
import com.xbank.opf.party.domain.model.ApertaImplementationReadinessDecision;
import com.xbank.opf.party.domain.model.ApertaRefinementCommand;
import com.xbank.opf.party.domain.model.ApertaRoadmapAuditRecord;
import com.xbank.opf.party.domain.model.ApertaRoadmapException;
import com.xbank.opf.party.domain.model.ApertaSpecificationStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RBAC-protected internal governance REST adapter for Project Aperta cross-border Open Finance
 * interoperability design notes and specification-before-implementation readiness checks (OPF-77).
 */
@RestController
public class ApertaInteroperabilityRoadmapController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";

    private final ManageApertaInteroperabilityRoadmapUseCase useCase;

    public ApertaInteroperabilityRoadmapController(ManageApertaInteroperabilityRoadmapUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/internal/sca/roadmap/aperta/design-notes")
    public ResponseEntity<ApertaDesignNote> registerDesignNote(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) DesignNoteRequestPayload payload,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String actor = resolveActor(authentication);
        List<ApertaExtensionMapping> mappings = toDomainMappings(
                payload == null ? null : payload.mappings(),
                payload == null ? null : payload.cardId(),
                actor,
                resolvedInteraction
        );
        Set<String> jurisdictions = payload == null || payload.participatingJurisdictions() == null
                ? Set.of()
                : new LinkedHashSet<>(payload.participatingJurisdictions());

        ApertaDesignNote note = useCase.registerDesignNote(new ApertaDesignNoteCommand(
                idempotencyKey,
                payload == null ? null : payload.cardId(),
                payload == null ? null : payload.title(),
                payload == null ? null : payload.sourcePublicationUrl(),
                jurisdictions,
                mappings,
                actor,
                resolvedInteraction
        ));
        HttpStatus status = note.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(REPLAY_HEADER, Boolean.toString(note.idempotentReplay()))
                .header(AUDIT_HASH_HEADER, note.auditHash())
                .body(note);
    }

    @GetMapping("/internal/sca/roadmap/aperta/design-notes")
    public ResponseEntity<ApertaDesignNoteListResponse> listDesignNotes(
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<ApertaDesignNote> items = useCase.listDesignNotes(limit);
        String headHash = useCase.currentAuditHeadHash();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, headHash)
                .body(new ApertaDesignNoteListResponse(
                        useCase.policy().specificationStatus(),
                        useCase.policy().implementationEnabled(),
                        items.size(),
                        items
                ));
    }

    @PostMapping("/internal/sca/roadmap/aperta/refinement-check")
    public ResponseEntity<ApertaImplementationReadinessDecision> evaluateRefinement(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) RefinementCheckPayload payload,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String actor = resolveActor(authentication);
        ApertaImplementationReadinessDecision decision = useCase.evaluateRefinement(new ApertaRefinementCommand(
                idempotencyKey,
                payload == null ? null : payload.cardId(),
                payload != null && payload.requestImplementationStart(),
                payload == null ? null : payload.publicSpecificationUri(),
                payload == null ? null : payload.publicSpecificationSha256(),
                actor,
                resolvedInteraction
        ));
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, decision.auditHash())
                .body(decision);
    }

    @GetMapping("/internal/sca/roadmap/aperta/audit-trail")
    public ResponseEntity<ApertaAuditTrailResponse> getAuditTrail(
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<ApertaRoadmapAuditRecord> entries = useCase.getAuditTrail(limit);
        boolean verified = useCase.verifyAuditIntegrity();
        String headHash = useCase.currentAuditHeadHash();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, headHash)
                .body(new ApertaAuditTrailResponse(
                        useCase.policy().specificationStatus(),
                        verified,
                        entries.size(),
                        headHash,
                        Instant.now(),
                        entries
                ));
    }

    @ExceptionHandler(ApertaRoadmapException.class)
    public ResponseEntity<ApertaErrorResponse> handleRoadmapException(ApertaRoadmapException ex) {
        return ResponseEntity.status(ex.httpStatus())
                .header(AUDIT_HASH_HEADER, ex.auditHash())
                .body(new ApertaErrorResponse(
                        ex.errorCode(),
                        ex.getMessage(),
                        ex.auditId(),
                        ex.auditSequence(),
                        ex.auditHash()
                ));
    }

    private static List<ApertaExtensionMapping> toDomainMappings(
            List<ExtensionMappingItem> rawItems,
            String cardId,
            String actor,
            String interactionId
    ) {
        if (rawItems == null || rawItems.isEmpty()) {
            return List.of();
        }
        List<ApertaExtensionMapping> out = new ArrayList<>(rawItems.size());
        for (ExtensionMappingItem item : rawItems) {
            if (item == null || item.dimension() == null || item.dimension().isBlank()) {
                throw new ApertaRoadmapException(
                        "INCOMPLETE_EXTENSION_POINT_MAPPING",
                        400,
                        "Mapping dimension must be one of CONSENT, IDENTITY, PAYMENT_INITIATION",
                        "aperta-req-invalid",
                        0L,
                        ApertaRoadmapAuditRecord.GENESIS_HASH
                );
            }
            ApertaExtensionDimension dim;
            try {
                dim = ApertaExtensionDimension.valueOf(item.dimension().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new ApertaRoadmapException(
                        "INVALID_EXTENSION_POINT_DIMENSION",
                        400,
                        "Unsupported Aperta extension dimension for " + (cardId == null ? "OPF-77" : cardId) + " by " + actor + " (" + interactionId + ")",
                        "aperta-req-invalid",
                        0L,
                        ApertaRoadmapAuditRecord.GENESIS_HASH
                );
            }
            out.add(new ApertaExtensionMapping(
                    dim,
                    item.crossBorderDifference(),
                    item.opfExtensionPoint(),
                    item.adapterBoundaryContract(),
                    item.bianServiceDomain()
            ));
        }
        return out;
    }

    private static String resolveActor(Authentication authentication) {
        return authentication == null || authentication.getName() == null || authentication.getName().isBlank()
                ? "internal-operator"
                : authentication.getName().trim();
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record ExtensionMappingItem(
            String dimension,
            String crossBorderDifference,
            String opfExtensionPoint,
            String adapterBoundaryContract,
            String bianServiceDomain
    ) {
    }

    public record DesignNoteRequestPayload(
            String cardId,
            String title,
            String sourcePublicationUrl,
            List<String> participatingJurisdictions,
            List<ExtensionMappingItem> mappings
    ) {
    }

    public record RefinementCheckPayload(
            String cardId,
            boolean requestImplementationStart,
            String publicSpecificationUri,
            String publicSpecificationSha256
    ) {
    }

    public record ApertaDesignNoteListResponse(
            ApertaSpecificationStatus specificationStatus,
            boolean implementationEnabled,
            int count,
            List<ApertaDesignNote> items
    ) {
    }

    public record ApertaAuditTrailResponse(
            ApertaSpecificationStatus specificationStatus,
            boolean chainVerified,
            int count,
            String headHash,
            Instant queriedAt,
            List<ApertaRoadmapAuditRecord> entries
    ) {
    }

    public record ApertaErrorResponse(
            String code,
            String message,
            String auditId,
            long auditSequence,
            String auditHash
    ) {
    }
}
