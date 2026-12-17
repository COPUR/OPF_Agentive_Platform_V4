package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.FxBeneficiaryOnboarding;
import com.xbank.opf.party.domain.model.FxQuote;
import com.xbank.opf.party.domain.model.FxRemittance;
import java.math.BigDecimal;
import java.util.List;

public interface ManageFxRemittanceUseCase {

    FxBeneficiaryOnboarding onboardBeneficiary(
            String consentId,
            String corridor,
            String beneficiaryName,
            String beneficiaryAccount,
            String kycTier
    );

    FxQuote requestQuote(
            String consentId,
            String idempotencyKey,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal sourceAmount
    );

    FxRemittance executeRemittance(
            String consentId,
            String idempotencyKey,
            String onboardingId,
            String quoteId,
            String purposeCode
    );

    FxRemittance approveRemittanceHitl(String remittanceId, String operatorSubject);

    FxRemittance getRemittance(String consentId, String remittanceId);

    List<FxRemittance> listRemittances(String consentId);
}
