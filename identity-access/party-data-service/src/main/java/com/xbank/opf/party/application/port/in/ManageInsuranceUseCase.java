package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.InsurancePolicySummary;
import com.xbank.opf.party.domain.model.InsuranceQuoteRequest;
import com.xbank.opf.party.domain.model.InsuranceSector;
import java.math.BigDecimal;
import java.util.List;

public interface ManageInsuranceUseCase {

    List<InsurancePolicySummary> listPolicies(String consentId);

    InsuranceQuoteRequest requestQuotes(
            String consentId,
            String idempotencyKey,
            InsuranceSector sector,
            String coverageDetails,
            BigDecimal sumInsured,
            String currency,
            List<String> lfiIds
    );

    InsuranceQuoteRequest acceptQuote(String quoteRequestId, String quoteId, String humanSubject);

    InsuranceQuoteRequest recordIssuanceWebhook(
            String quoteRequestId,
            String eventId,
            String issuedPolicyNumber,
            String traceparent
    );

    InsuranceQuoteRequest getQuoteRequest(String consentId, String quoteRequestId);

    List<InsuranceQuoteRequest> listQuoteRequests(String consentId);
}
