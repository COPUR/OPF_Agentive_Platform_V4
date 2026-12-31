package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageApertaInteroperabilityRoadmapUseCase;
import com.xbank.opf.party.domain.model.ApertaDesignNote;
import com.xbank.opf.party.domain.model.ApertaDesignNoteCommand;
import com.xbank.opf.party.domain.model.ApertaExtensionDimension;
import com.xbank.opf.party.domain.model.ApertaExtensionMapping;
import com.xbank.opf.party.domain.model.ApertaImplementationReadinessDecision;
import com.xbank.opf.party.domain.model.ApertaRefinementCommand;
import com.xbank.opf.party.domain.model.ApertaRoadmapAuditRecord;
import com.xbank.opf.party.domain.model.ApertaRoadmapException;
import com.xbank.opf.party.domain.model.ApertaRoadmapPolicy;
import com.xbank.opf.party.domain.model.ApertaSpecificationStatus;
import com.xbank.opf.party.domain.port.out.ApertaDesignNoteStorePort;
import com.xbank.opf.party.domain.port.out.ApertaRoadmapAuditPort;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Java 25 application service governing Project Aperta cross-border Open Finance interoperability
 * design notes and enforcing the fail-closed specification-before-implementation gate (OPF-77).
 */
public final class ApertaInteroperabilityRoadmapService implements ManageApertaInteroperabilityRoadmapUseCase {

    private final ApertaRoadmapPolicy policy;
    private final ApertaDesignNoteStorePort noteStore;
    private final ApertaRoadmapAuditPort auditPort;
    private final Clock clock;
    private final Object commandLock = new Object();

    public ApertaInteroperabilityRoadmapService(
            ApertaRoadmapPolicy policy,
            ApertaDesignNoteStorePort noteStore,
            ApertaRoadmapAuditPort auditPort,
            Clock clock
    ) {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.noteStore = Objects.requireNonNull(noteStore, "noteStore must not be null");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ApertaRoadmapPolicy policy() {
        return policy;
    }

    @Override
    public ApertaDesignNote registerDesignNote(ApertaDesignNoteCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        Instant now = Instant.now(clock);
        String cardId = normalizeCardId(command.cardId());
        String actor = normalizeActor(command.authorRole());
        String interactionId = normalizeInteraction(command.interactionId());

        if (!policy.enabled()) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "APERTA_ROADMAP_FEATURE_DISABLED", 503,
                    "Project Aperta roadmap governance feature is disabled", actor, interactionId, now);
        }

        String idempotencyKey = command.idempotencyKey() == null ? "" : command.idempotencyKey().trim();
        if (idempotencyKey.isEmpty()) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "MISSING_IDEMPOTENCY_KEY", 400,
                    "Idempotency-Key header is required for Project Aperta design-note registration",
                    actor, interactionId, now);
        }

        String title = command.title() == null ? "" : command.title().trim();
        if (title.isEmpty()) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "INVALID_DESIGN_NOTE_TITLE", 400,
                    "Design note title must not be blank", actor, interactionId, now);
        }

        String sourceUrl = command.sourcePublicationUrl() == null ? "" : command.sourcePublicationUrl().trim();
        if (!ApertaRoadmapPolicy.isHttpsUri(sourceUrl)) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "INVALID_SOURCE_PUBLICATION_URL", 400,
                    "Published Project Aperta source URL must be a valid HTTPS URI", actor, interactionId, now);
        }

        Set<String> normalizedJurisdictions = normalizeJurisdictions(command.participatingJurisdictions());
        if (normalizedJurisdictions.isEmpty()
                || !policy.participatingJurisdictions().containsAll(normalizedJurisdictions)) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "UNSUPPORTED_APERTA_JURISDICTION", 400,
                    "Participating jurisdictions must be non-empty and within configured Aperta jurisdictions",
                    actor, interactionId, now);
        }

        List<ApertaExtensionMapping> sortedMappings = validateAndSortMappings(
                command.mappings(), cardId, actor, interactionId, now
        );

        String fingerprint = computeDesignNoteFingerprint(
                cardId, title, sourceUrl, normalizedJurisdictions, sortedMappings
        );

        synchronized (commandLock) {
            Optional<ApertaDesignNote> existing = noteStore.findByIdempotencyKey(idempotencyKey);
            if (existing.isPresent()) {
                ApertaDesignNote prev = existing.get();
                if (!prev.payloadFingerprint().equals(fingerprint)) {
                    throw reject(cardId, "REGISTER_DESIGN_NOTE", "IDEMPOTENCY_KEY_PAYLOAD_CONFLICT", 409,
                            "Idempotency-Key already used with a different Project Aperta design-note payload",
                            actor, interactionId, now);
                }
                return prev.asReplay();
            }

            ApertaRoadmapAuditRecord audit = auditPort.append(
                    cardId,
                    "REGISTER_DESIGN_NOTE",
                    ApertaRoadmapAuditRecord.Outcome.ACCEPTED,
                    "DESIGN_NOTE_EXTENSION_POINTS_MAPPED",
                    actor,
                    interactionId,
                    now
            );

            boolean implementationAuthorized = policy.implementationEnabled() && policy.hasRatifiedPublicSpecification();
            ApertaDesignNote created = new ApertaDesignNote(
                    "aperta-dn-" + UUID.randomUUID(),
                    idempotencyKey,
                    fingerprint,
                    cardId,
                    title,
                    sourceUrl,
                    policy.specificationStatus(),
                    implementationAuthorized,
                    false,
                    normalizedJurisdictions,
                    sortedMappings,
                    actor,
                    audit.entryHash(),
                    now
            );
            return noteStore.save(created);
        }
    }

    @Override
    public List<ApertaDesignNote> listDesignNotes(int limit) {
        int bounded = clampLimit(limit);
        return noteStore.findAll(bounded);
    }

    @Override
    public ApertaImplementationReadinessDecision evaluateRefinement(ApertaRefinementCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        Instant now = Instant.now(clock);
        String cardId = normalizeCardId(command.cardId());
        String actor = normalizeActor(command.actorRole());
        String interactionId = normalizeInteraction(command.interactionId());

        if (!policy.enabled()) {
            throw reject(cardId, "EVALUATE_REFINEMENT", "APERTA_ROADMAP_FEATURE_DISABLED", 503,
                    "Project Aperta roadmap governance feature is disabled", actor, interactionId, now);
        }

        if (!command.requestImplementationStart()) {
            ApertaRoadmapAuditRecord audit = auditPort.append(
                    cardId,
                    "EVALUATE_REFINEMENT",
                    ApertaRoadmapAuditRecord.Outcome.ACCEPTED,
                    "DESIGN_NOTE_ONLY_NO_PUBLIC_SPEC",
                    actor,
                    interactionId,
                    now
            );
            return new ApertaImplementationReadinessDecision(
                    "aperta-ref-" + UUID.randomUUID(),
                    cardId,
                    policy.specificationStatus(),
                    false,
                    "DESIGN_NOTE_ONLY_NO_PUBLIC_SPEC",
                    "Card refined as roadmap design note only; no runtime cross-border implementation started",
                    audit.entryHash(),
                    now
            );
        }

        if (policy.specificationStatus() != ApertaSpecificationStatus.RATIFIED_PUBLIC_TECHNICAL_SPEC
                || !policy.implementationEnabled()
                || !policy.hasRatifiedPublicSpecification()) {
            throw reject(
                    cardId,
                    "EVALUATE_REFINEMENT",
                    "SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION",
                    409,
                    "No public technical specification exists for Project Aperta; runtime implementation is blocked fail-closed",
                    actor,
                    interactionId,
                    now
            );
        }

        String reqUri = command.publicSpecificationUri() == null ? "" : command.publicSpecificationUri().trim();
        String reqSha = command.publicSpecificationSha256() == null
                ? ""
                : command.publicSpecificationSha256().trim().toLowerCase(Locale.ROOT);
        if (!policy.publicSpecificationUri().equals(reqUri)
                || !policy.publicSpecificationSha256().equals(reqSha)) {
            throw reject(
                    cardId,
                    "EVALUATE_REFINEMENT",
                    "SPECIFICATION_DIGEST_MISMATCH",
                    409,
                    "Provided public technical specification URI or SHA-256 digest does not match ratified configuration",
                    actor,
                    interactionId,
                    now
            );
        }

        if (!noteStore.hasNotesForCard(cardId)) {
            throw reject(
                    cardId,
                    "EVALUATE_REFINEMENT",
                    "DESIGN_NOTE_REQUIRED_BEFORE_IMPLEMENTATION",
                    409,
                    "A verified Project Aperta design note mapping CONSENT, IDENTITY, and PAYMENT_INITIATION is required before implementation",
                    actor,
                    interactionId,
                    now
            );
        }

        ApertaRoadmapAuditRecord audit = auditPort.append(
                cardId,
                "EVALUATE_REFINEMENT",
                ApertaRoadmapAuditRecord.Outcome.ACCEPTED,
                "IMPLEMENTATION_PERMITTED_WITH_RATIFIED_SPEC",
                actor,
                interactionId,
                now
        );
        return new ApertaImplementationReadinessDecision(
                "aperta-ref-" + UUID.randomUUID(),
                cardId,
                policy.specificationStatus(),
                true,
                "IMPLEMENTATION_PERMITTED_WITH_RATIFIED_SPEC",
                "Ratified public technical specification and extension-point design note verified",
                audit.entryHash(),
                now
        );
    }

    @Override
    public List<ApertaRoadmapAuditRecord> getAuditTrail(int limit) {
        int bounded = clampLimit(limit);
        return auditPort.findRecent(bounded);
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyIntegrity();
    }

    @Override
    public String currentAuditHeadHash() {
        return auditPort.currentHeadHash();
    }

    private int clampLimit(int requested) {
        if (requested < 1) {
            return 1;
        }
        return Math.min(requested, policy.maxItems());
    }

    private List<ApertaExtensionMapping> validateAndSortMappings(
            List<ApertaExtensionMapping> mappings,
            String cardId,
            String actor,
            String interactionId,
            Instant now
    ) {
        if (mappings == null || mappings.isEmpty()) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "INCOMPLETE_EXTENSION_POINT_MAPPING", 400,
                    "Design note must map CONSENT, IDENTITY, and PAYMENT_INITIATION extension points",
                    actor, interactionId, now);
        }
        Set<ApertaExtensionDimension> seen = EnumSet.noneOf(ApertaExtensionDimension.class);
        List<ApertaExtensionMapping> cleaned = new ArrayList<>(mappings.size());
        for (ApertaExtensionMapping mapping : mappings) {
            if (mapping == null || !mapping.isComplete()) {
                throw reject(cardId, "REGISTER_DESIGN_NOTE", "INCOMPLETE_EXTENSION_POINT_MAPPING", 400,
                        "Every Project Aperta extension mapping must populate difference, extension point, adapter boundary, and BIAN domain",
                        actor, interactionId, now);
            }
            if (!seen.add(mapping.dimension())) {
                throw reject(cardId, "REGISTER_DESIGN_NOTE", "DUPLICATE_EXTENSION_POINT_DIMENSION", 400,
                        "Duplicate mapping for dimension " + mapping.dimension(),
                        actor, interactionId, now);
            }
            cleaned.add(mapping);
        }
        if (!seen.containsAll(EnumSet.allOf(ApertaExtensionDimension.class))) {
            throw reject(cardId, "REGISTER_DESIGN_NOTE", "INCOMPLETE_EXTENSION_POINT_MAPPING", 400,
                    "Design note must map all three cross-border dimensions: CONSENT, IDENTITY, and PAYMENT_INITIATION",
                    actor, interactionId, now);
        }
        cleaned.sort(Comparator.comparing(m -> m.dimension().name()));
        return List.copyOf(cleaned);
    }

    private static Set<String> normalizeJurisdictions(Set<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        List<String> sorted = new ArrayList<>();
        for (String item : raw) {
            if (item == null || item.isBlank()) {
                return Set.of();
            }
            sorted.add(item.trim().toUpperCase(Locale.ROOT));
        }
        sorted.sort(String::compareTo);
        return new LinkedHashSet<>(sorted);
    }

    private static String computeDesignNoteFingerprint(
            String cardId,
            String title,
            String sourceUrl,
            Set<String> jurisdictions,
            List<ApertaExtensionMapping> sortedMappings
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(cardId).append('|').append(title).append('|').append(sourceUrl).append('|');
        sb.append(String.join(",", jurisdictions)).append('|');
        for (ApertaExtensionMapping m : sortedMappings) {
            sb.append(m.dimension().name()).append(':')
                    .append(m.crossBorderDifference()).append(':')
                    .append(m.opfExtensionPoint()).append(':')
                    .append(m.adapterBoundaryContract()).append(':')
                    .append(m.bianServiceDomain()).append(';');
        }
        return ApertaRoadmapAuditRecord.sha256Hex(sb.toString());
    }

    private ApertaRoadmapException reject(
            String cardId,
            String action,
            String errorCode,
            int httpStatus,
            String message,
            String actor,
            String interactionId,
            Instant now
    ) {
        ApertaRoadmapAuditRecord audit = auditPort.append(
                cardId,
                action,
                ApertaRoadmapAuditRecord.Outcome.BLOCKED,
                errorCode,
                actor,
                interactionId,
                now
        );
        return new ApertaRoadmapException(
                errorCode,
                httpStatus,
                message,
                audit.auditId(),
                audit.sequence(),
                audit.entryHash()
        );
    }

    private static String normalizeCardId(String cardId) {
        return cardId == null || cardId.isBlank() ? "OPF-77" : cardId.trim();
    }

    private static String normalizeActor(String actor) {
        return actor == null || actor.isBlank() ? "internal-operator" : actor.trim();
    }

    private static String normalizeInteraction(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }
}
