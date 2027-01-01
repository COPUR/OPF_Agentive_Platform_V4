package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.TppLocalO3Artifacts;
import com.xbank.opf.party.domain.port.out.TppLocalO3PreparationStorePort;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Bounded O(1)-idempotency-lookup in-memory store for TPP local O3 preparation artifacts (OPF-142).
 */
@Component
public class InMemoryTppLocalO3PreparationStoreAdapter implements TppLocalO3PreparationStorePort {

    private final int maxCapacity;
    private final Map<String, TppLocalO3Artifacts> byIdempotencyKey = new ConcurrentHashMap<>();
    private final Deque<String> insertionOrder = new ArrayDeque<>();
    private final Object lock = new Object();

    public InMemoryTppLocalO3PreparationStoreAdapter() {
        this(50);
    }

    public InMemoryTppLocalO3PreparationStoreAdapter(int maxCapacity) {
        this.maxCapacity = Math.max(1, maxCapacity);
    }

    @Override
    public Optional<TppLocalO3Artifacts> findByIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(byIdempotencyKey.get(idempotencyKey));
    }

    @Override
    public TppLocalO3Artifacts save(TppLocalO3Artifacts artifacts) {
        synchronized (lock) {
            String key = artifacts.idempotencyKey();
            if (!byIdempotencyKey.containsKey(key)) {
                while (insertionOrder.size() >= maxCapacity) {
                    String evicted = insertionOrder.pollFirst();
                    if (evicted != null) {
                        byIdempotencyKey.remove(evicted);
                    }
                }
                insertionOrder.addLast(key);
            }
            byIdempotencyKey.put(key, artifacts);
            return artifacts;
        }
    }

    @Override
    public List<TppLocalO3Artifacts> findAll(int limit) {
        int bounded = Math.max(1, Math.min(limit, maxCapacity));
        synchronized (lock) {
            List<TppLocalO3Artifacts> result = new ArrayList<>(Math.min(bounded, insertionOrder.size()));
            var iter = insertionOrder.descendingIterator();
            while (iter.hasNext() && result.size() < bounded) {
                TppLocalO3Artifacts item = byIdempotencyKey.get(iter.next());
                if (item != null) {
                    result.add(item);
                }
            }
            return List.copyOf(result);
        }
    }

    @Override
    public int count() {
        return byIdempotencyKey.size();
    }
}
