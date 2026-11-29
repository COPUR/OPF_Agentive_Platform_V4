package com.xbank.opf.cognitive.domain.port.out;

/**
 * Outbound port for resolving a verified caller principal from an authorization credential.
 */
public interface PrincipalResolverPort {
    String resolvePrincipal(String authorizationHeader);
}
