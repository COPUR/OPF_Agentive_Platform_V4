package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.InsuranceQuoteRequest;
import com.xbank.opf.party.domain.port.out.InsuranceRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryInsuranceRepositoryAdapter implements InsuranceRepositoryPort {

    private final ConcurrentMap<String, InsuranceQuoteRequest> requests = new ConcurrentHashMap<>();

    @Override
    public InsuranceQuoteRequest saveQuoteRequest(InsuranceQuoteRequest request) {
        requests.put(request.quoteRequestId(), request);
        return request;
    }

    @Override
    public boolean compareAndSetQuoteRequest(InsuranceQuoteRequest updated, long expectedVersion) {
        InsuranceQuoteRequest existing = requests.get(updated.quoteRequestId());
        if (existing == null || existing.version() != expectedVersion) {
            return false;
        }
        return requests.replace(updated.quoteRequestId(), existing, updated);
    }

    @Override
    public Optional<InsuranceQuoteRequest> findQuoteRequestById(String quoteRequestId) {
        return Optional.ofNullable(requests.get(quoteRequestId));
    }

    @Override
    public Optional<InsuranceQuoteRequest> findQuoteRequestByIdempotencyKey(String consentId, String idempotencyKey) {
        return requests.values().stream()
                .filter(r -> r.consentId().equals(consentId) && r.idempotencyKey().equals(idempotencyKey))
                .findFirst();
    }

    @Override
    public List<InsuranceQuoteRequest> findQuoteRequestsByConsent(String consentId, int limit) {
        return requests.values().stream()
                .filter(r -> r.consentId().equals(consentId))
                .sorted(Comparator.comparing(InsuranceQuoteRequest::createdAt)
                        .thenComparing(InsuranceQuoteRequest::quoteRequestId))
                .limit(Math.max(1, limit))
                .toList();
    }
}
