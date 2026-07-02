package com.xbank.opf.party.application.port.in;

import com.xbank.opf.party.domain.model.Consent;
import java.time.Duration;

public interface ManageConsentUseCase {
    Consent createConsent(String requestedScopes, Duration ttl);

    Consent authorizeConsent(String consentId);

    Consent revokeConsent(String consentId);

    Consent getConsent(String consentId);

    Consent validateAuthorizedConsent(String consentId, String requestedScopes);
}
