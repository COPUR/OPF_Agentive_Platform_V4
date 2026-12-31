package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ApertaDesignNote;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for persisting and retrieving idempotent Project Aperta design notes (OPF-77).
 */
public interface ApertaDesignNoteStorePort {

    Optional<ApertaDesignNote> findByIdempotencyKey(String idempotencyKey);

    ApertaDesignNote save(ApertaDesignNote note);

    List<ApertaDesignNote> findAll(int limit);

    boolean hasNotesForCard(String cardId);
}
