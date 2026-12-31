package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.CaapAugmentedConsent;
import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapOperationStatus;
import com.xbank.opf.party.domain.model.CaapRegistration;
import com.xbank.opf.party.domain.port.out.CaapRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class InMemoryCaapRepositoryAdapter implements CaapRepositoryPort {

    private final Map<String, IdempotencyEntry> idempotencyStore = new ConcurrentHashMap<>();
    private final Map<String, CaapRegistration> registrations = new ConcurrentHashMap<>();
    private final Map<String, CaapAugmentedConsent> augmentedConsents = new ConcurrentHashMap<>();
    private final Map<String, CaapChallenge> challenges = new ConcurrentHashMap<>();
    private final Map<String, CaapCustomerHolding> holdings = new ConcurrentHashMap<>();

    @Override
    public Optional<IdempotencyEntry> findIdempotency(String idempotencyKey) {
        return Optional.ofNullable(idempotencyStore.get(idempotencyKey));
    }

    @Override
    public void saveIdempotency(IdempotencyEntry entry) {
        idempotencyStore.put(entry.idempotencyKey(), entry);
    }

    @Override
    public CaapRegistration saveRegistration(CaapRegistration registration) {
        registrations.put(registration.registrationId(), registration);
        return registration;
    }

    @Override
    public Optional<CaapRegistration> findRegistrationById(String registrationId) {
        return Optional.ofNullable(registrations.get(registrationId));
    }

    @Override
    public Optional<CaapRegistration> findActiveRegistrationByCustomerId(String customerId) {
        return registrations.values().stream()
                .filter(r -> r.customerId().equals(customerId) && r.status() == CaapOperationStatus.ACTIVE)
                .max(Comparator.comparing(CaapRegistration::updatedAt));
    }

    @Override
    public int countRegistrations() {
        return registrations.size();
    }

    @Override
    public CaapAugmentedConsent saveAugmentedConsent(CaapAugmentedConsent augmentedConsent) {
        augmentedConsents.put(augmentedConsent.consentId(), augmentedConsent);
        return augmentedConsent;
    }

    @Override
    public Optional<CaapAugmentedConsent> findAugmentedConsent(String consentId) {
        return Optional.ofNullable(augmentedConsents.get(consentId));
    }

    @Override
    public CaapChallenge saveChallenge(CaapChallenge challenge) {
        challenges.put(challenge.challengeId(), challenge);
        return challenge;
    }

    @Override
    public Optional<CaapChallenge> findChallengeById(String challengeId) {
        return Optional.ofNullable(challenges.get(challengeId));
    }

    @Override
    public Optional<CaapChallenge> findVerifiedChallengeByConsentId(String consentId) {
        return challenges.values().stream()
                .filter(c -> c.consentId().equals(consentId) && c.status() == CaapOperationStatus.VERIFIED)
                .max(Comparator.comparing(CaapChallenge::completedAt));
    }

    @Override
    public void saveHolding(CaapCustomerHolding holding) {
        holdings.put(holding.holdingId(), holding);
    }

    @Override
    public List<CaapCustomerHolding> listHoldingsByCustomerId(String customerId, int limit) {
        return holdings.values().stream()
                .filter(h -> h.customerId().equals(customerId))
                .sorted(Comparator.comparing(CaapCustomerHolding::holdingId))
                .limit(Math.max(1, limit))
                .toList();
    }
}
