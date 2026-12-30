package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.domain.model.FxRemittance;
import com.xbank.opf.party.domain.port.out.FxRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryFxRepositoryAdapter implements FxRepositoryPort {

    private final ConcurrentMap<String, FxBeneficiaryOnboarding> onboardings = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, FxQuote> quotes = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, FxRemittance> remittances = new ConcurrentHashMap<>();

    @Override
    public FxBeneficiaryOnboarding saveOnboarding(FxBeneficiaryOnboarding onboarding) {
        onboardings.put(onboarding.onboardingId(), onboarding);
        return onboarding;
    }

    @Override
    public Optional<FxBeneficiaryOnboarding> findOnboardingById(String onboardingId) {
        return Optional.ofNullable(onboardings.get(onboardingId));
    }

    @Override
    public FxQuote saveQuote(FxQuote quote) {
        quotes.put(quote.quoteId(), quote);
        return quote;
    }

    @Override
    public Optional<FxQuote> findQuoteById(String quoteId) {
        return Optional.ofNullable(quotes.get(quoteId));
    }

    @Override
    public Optional<FxQuote> findQuoteByIdempotencyKey(String consentId, String idempotencyKey) {
        return quotes.values().stream()
                .filter(q -> q.consentId().equals(consentId) && q.idempotencyKey().equals(idempotencyKey))
                .findFirst();
    }

    @Override
    public FxRemittance saveRemittance(FxRemittance remittance) {
        remittances.put(remittance.remittanceId(), remittance);
        return remittance;
    }

    @Override
    public boolean compareAndSetRemittance(FxRemittance updated, long expectedVersion) {
        FxRemittance existing = remittances.get(updated.remittanceId());
        if (existing == null || existing.version() != expectedVersion) {
            return false;
        }
        return remittances.replace(updated.remittanceId(), existing, updated);
    }

    @Override
    public Optional<FxRemittance> findRemittanceById(String remittanceId) {
        return Optional.ofNullable(remittances.get(remittanceId));
    }

    @Override
    public Optional<FxRemittance> findRemittanceByIdempotencyKey(String consentId, String idempotencyKey) {
        return remittances.values().stream()
                .filter(r -> r.consentId().equals(consentId) && r.idempotencyKey().equals(idempotencyKey))
                .findFirst();
    }

    @Override
    public List<FxRemittance> findRemittancesByConsent(String consentId, int limit) {
        return remittances.values().stream()
                .filter(r -> r.consentId().equals(consentId))
                .sorted(Comparator.comparing(FxRemittance::createdAt)
                        .thenComparing(FxRemittance::remittanceId))
                .limit(Math.max(1, limit))
                .toList();
    }
}
