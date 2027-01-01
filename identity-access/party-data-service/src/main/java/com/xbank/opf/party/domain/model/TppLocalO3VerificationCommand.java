package com.xbank.opf.party.domain.model;

/**
 * Command to cryptographically verify locally produced Encrypted PII, PAR Request Object JWT,
 * and private_key_jwt Client Assertion artifacts (OPF-142).
 */
public record TppLocalO3VerificationCommand(
        String expectedClientId,
        String expectedIssuer,
        String expectedCreditorIban,
        String expectedUserName,
        String expectedTradingName,
        String encryptedPiiJwe,
        String parRequestObjectJwt,
        String clientAssertionJwt,
        String actorRole,
        String interactionId
) {
}
