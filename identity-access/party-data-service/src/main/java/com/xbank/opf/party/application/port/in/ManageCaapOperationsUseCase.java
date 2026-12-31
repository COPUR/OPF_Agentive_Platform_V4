package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.CaapAugmentedConsent;
import com.xbank.opf.party.domain.model.CaapChallenge;
import com.xbank.opf.party.domain.model.CaapConsentValidationResult;
import com.xbank.opf.party.domain.model.CaapCustomerHolding;
import com.xbank.opf.party.domain.model.CaapDecryptedPiiResult;
import com.xbank.opf.party.domain.model.CaapRegistration;
import java.util.List;

/**
 * Inbound application port exposing all 10 UAE Open Finance Ozone Connect CAAP v2.1 LFI operations.
 */
public interface ManageCaapOperationsUseCase {

    CaapRegistration initialiseRegistration(
            String idempotencyKey,
            String customerId,
            String lfiOrganisationId,
            String assuranceMethod
    );

    CaapRegistration completeRegistration(
            String idempotencyKey,
            String registrationId,
            String assuranceReference
    );

    CaapRegistration deregister(
            String idempotencyKey,
            String registrationId,
            String reason
    );

    CaapAugmentedConsent augmentConsent(
            String idempotencyKey,
            String consentId,
            String customerId,
            List<String> selectedAccountIds,
            List<String> selectedPolicyIds
    );

    CaapConsentValidationResult validateConsent(
            String consentId,
            String customerId
    );

    CaapChallenge initialiseChallenge(
            String idempotencyKey,
            String consentId,
            String customerId,
            String challengeChannel
    );

    CaapChallenge queryChallenge(String challengeId);

    CaapChallenge completeChallenge(
            String idempotencyKey,
            String challengeId,
            String outcome,
            String verificationAssertion
    );

    CaapDecryptedPiiResult decryptPii(String compactJwe, String purpose);

    List<CaapCustomerHolding> listCustomerHoldings(String customerId, int requestedLimit);
}
