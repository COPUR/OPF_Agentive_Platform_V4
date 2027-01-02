package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ApertaDesignNote;
import com.xbank.opf.party.domain.port.out.ApertaDesignNoteStorePort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Thread-safe bounded in-memory adapter for Project Aperta cross-border design notes (OPF-77).
 */
@Component
public class InMemoryApertaDesignNoteStoreAdapter implements ApertaDesignNoteStorePort {

    private final Map<String, ApertaDesignNote> byIdempotencyKey = new LinkedHashMap<>();

    @Override
    public synchronized Optional<ApertaDesignNote> findByIdempotencyKey(String idempotencyKey) {
        return Optional.ofNullable(byIdempotencyKey.get(idempotencyKey));
    }

    @Override
    public synchronized ApertaDesignNote save(ApertaDesignNote note) {
        byIdempotencyKey.put(note.idempotencyKey(), note);
        return note;
    }

    @Override
    public synchronized List<ApertaDesignNote> findAll(int limit) {
        if (limit < 1 || byIdempotencyKey.isEmpty()) {
            return List.of();
        }
        List<ApertaDesignNote> values = new ArrayList<>(byIdempotencyKey.values());
        int fromIndex = Math.max(0, values.size() - limit);
        List<ApertaDesignNote> slice = new ArrayList<>(values.subList(fromIndex, values.size()));
        java.util.Collections.reverse(slice);
        return List.copyOf(slice);
    }

    @Override
    public synchronized boolean hasNotesForCard(String cardId) {
        if (cardId == null || cardId.isBlank()) {
            return false;
        }
        String target = cardId.trim();
        for (ApertaDesignNote note : byIdempotencyKey.values()) {
            if (target.equalsIgnoreCase(note.cardId())) {
                return true;
            }
        }
        return false;
    }
}
