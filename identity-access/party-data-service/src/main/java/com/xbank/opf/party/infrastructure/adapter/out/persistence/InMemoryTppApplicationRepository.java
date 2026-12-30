package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.port.out.TppApplicationRepositoryPort;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "opf.persistence.mode", havingValue = "memory", matchIfMissing = true)
public class InMemoryTppApplicationRepository implements TppApplicationRepositoryPort {
    private final ConcurrentMap<String, TppApplication> applications = new ConcurrentHashMap<>();

    @Override
    public TppApplication save(TppApplication application) {
        applications.put(application.applicationId(), application);
        return application;
    }

    @Override
    public Optional<TppApplication> findById(String applicationId) {
        return Optional.ofNullable(applications.get(applicationId));
    }

    public List<TppApplication> snapshot(int limit) {
        return applications.values().stream().limit(Math.max(1, limit)).toList();
    }
}
