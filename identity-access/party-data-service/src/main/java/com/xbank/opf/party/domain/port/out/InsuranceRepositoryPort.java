package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.InsuranceQuoteRequest;
import java.util.List;
import java.util.Optional;

public interface InsuranceRepositoryPort {

    InsuranceQuoteRequest saveQuoteRequest(InsuranceQuoteRequest request);

    boolean compareAndSetQuoteRequest(InsuranceQuoteRequest updated, long expectedVersion);

    Optional<InsuranceQuoteRequest> findQuoteRequestById(String quoteRequestId);

    Optional<InsuranceQuoteRequest> findQuoteRequestByIdempotencyKey(String consentId, String idempotencyKey);

    List<InsuranceQuoteRequest> findQuoteRequestsByConsent(String consentId, int limit);
}
