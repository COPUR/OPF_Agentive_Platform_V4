package com.xbank.opf.party.domain.model;

/**
 * Immutable request-boundary evaluation context for Ozone Connect Base URL access control (OPF-141).
 * Evaluates strictly against {@code realSourceIp} and explicitly ignores caller-set {@code xForwardedFor}
 * and {@code xRealIp} headers except to detect and audit spoofing attempts.
 */
public record OzoneConnectAccessContext(
        String realSourceIp,
        String xForwardedFor,
        String xRealIp,
        String httpMethod,
        String requestPath,
        boolean mtlsCertificatePresented,
        String clientCertificateSubject,
        String jwtSubjectOrClientId,
        boolean edgeGatewayVerified,
        String edgeGatewayPrincipal,
        String interactionId
) {
    public boolean hasForwardedIpHeader() {
        return (xForwardedFor != null && !xForwardedFor.isBlank())
                || (xRealIp != null && !xRealIp.isBlank());
    }
}
