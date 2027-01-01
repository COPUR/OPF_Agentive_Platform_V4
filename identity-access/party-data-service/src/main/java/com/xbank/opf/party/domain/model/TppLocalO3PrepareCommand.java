package com.xbank.opf.party.domain.model;

/**
 * Command requesting local execution of the three Nebras TPP sandbox O3 functions (OPF-142).
 */
public record TppLocalO3PrepareCommand(
        String idempotencyKey,
        String specRelease,
        String clientId,
        String issuer,
        String signingKid,
        String lfiEncryptionKid,
        String redirectUri,
        String scope,
        String responseType,
        String consentId,
        String creditorIban,
        String userName,
        String tradingName,
        String creditorName,
        String paymentContextCode,
        String pkceCodeVerifier,
        String state,
        String nonce,
        int ttlSeconds,
        boolean useHostedO3Utils,
        String hostedO3EndpointOverride,
        String actorRole,
        String interactionId
) {
}
