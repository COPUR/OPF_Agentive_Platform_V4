package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.CaapAugmentedConsent;
import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapRegistration;
import java.util.List;
import java.util.Optional;

/**
 * Outbound repository port for Ozone Connect CAAP v2.1 state and atomic idempotency records.
 */
public interface CaapRepositoryPort {

    record IdempotencyEntry(String idempotencyKey, String operation, String fingerprint, Object result) {}

    Optional<IdempotencyEntry> findIdempotency(String idempotencyKey);

    void saveIdempotency(IdempotencyEntry entry);

    CaapRegistration saveRegistration(CaapRegistration registration);

    Optional<CaapRegistration> findRegistrationById(String registrationId);

    Optional<CaapRegistration> findActiveRegistrationByCustomerId(String customerId);

    int countRegistrations();

    CaapAugmentedConsent saveAugmentedConsent(CaapAugmentedConsent augmentedConsent);

    Optional<CaapAugmentedConsent> findAugmentedConsent(String consentId);

    CaapChallenge saveChallenge(CaapChallenge challenge);

    Optional<CaapChallenge> findChallengeById(String challengeId);

    Optional<CaapChallenge> findVerifiedChallengeByConsentId(String consentId);

    void saveHolding(CaapCustomerHolding holding);

    List<CaapCustomerHolding> listHoldingsByCustomerId(String customerId, int limit);
}
