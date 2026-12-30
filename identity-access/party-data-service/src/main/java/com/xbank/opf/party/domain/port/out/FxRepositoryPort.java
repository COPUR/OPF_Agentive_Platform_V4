package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.domain.model.FxRemittance;
import java.util.List;
import java.util.Optional;

public interface FxRepositoryPort {

    FxBeneficiaryOnboarding saveOnboarding(FxBeneficiaryOnboarding onboarding);

    Optional<FxBeneficiaryOnboarding> findOnboardingById(String onboardingId);

    FxQuote saveQuote(FxQuote quote);

    Optional<FxQuote> findQuoteById(String quoteId);

    Optional<FxQuote> findQuoteByIdempotencyKey(String consentId, String idempotencyKey);

    FxRemittance saveRemittance(FxRemittance remittance);

    boolean compareAndSetRemittance(FxRemittance updated, long expectedVersion);

    Optional<FxRemittance> findRemittanceById(String remittanceId);

    Optional<FxRemittance> findRemittanceByIdempotencyKey(String consentId, String idempotencyKey);

    List<FxRemittance> findRemittancesByConsent(String consentId, int limit);
}
