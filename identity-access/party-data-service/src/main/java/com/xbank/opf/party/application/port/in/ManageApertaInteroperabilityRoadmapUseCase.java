package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.ApertaDesignNote;
import com.xbank.opf.party.domain.model.ApertaDesignNoteCommand;
import com.xbank.opf.party.domain.model.ApertaImplementationReadinessDecision;
import com.xbank.opf.party.domain.model.ApertaRefinementCommand;
import com.xbank.opf.party.domain.model.ApertaRoadmapAuditRecord;
import com.xbank.opf.party.domain.model.ApertaRoadmapPolicy;
import java.util.List;

/**
 * Inbound hexagonal use case for Project Aperta cross-border Open Finance interoperability
 * design-note registration and specification-before-implementation readiness gate (OPF-77).
 */
public interface ManageApertaInteroperabilityRoadmapUseCase {

    ApertaRoadmapPolicy policy();

    ApertaDesignNote registerDesignNote(ApertaDesignNoteCommand command);

    List<ApertaDesignNote> listDesignNotes(int limit);

    ApertaImplementationReadinessDecision evaluateRefinement(ApertaRefinementCommand command);

    List<ApertaRoadmapAuditRecord> getAuditTrail(int limit);

    boolean verifyAuditIntegrity();

    String currentAuditHeadHash();
}
