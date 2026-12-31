package com.xbank.opf.party.domain.model;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable pure-Java domain policy defining mandatory Nebras API Hub egress IP allowlisting,
 * direct-origin isolation, and defence-in-depth API Hub identity pinning in front of the
 * Ozone Connect Base URL (OPF-141, Nebras 28 Dec 2026 standards update for API Hub v2.1 and v2.2-rc2).
 */
public record OzoneConnectAllowlistPolicy(
        boolean enabled,
        OzoneConnectEnvironment environment,
        Set<String> allowedEgressIps,
        Set<String> temporaryTesterIps,
        boolean requireEdgeGatewayIsolation,
        Set<String> trustedEdgePrincipals,
        boolean requireApiHubPinning,
        Set<String> pinnedApiHubCertificateSubjects,
        Set<String> pinnedApiHubJwtSubjects,
        Set<String> protectedPathPrefixes,
        int maxAuditReturnItems
) {
    public static final String NEBRAS_PRE_PRODUCTION_EGRESS_IP = "20.233.146.165";
    public static final String NEBRAS_PRODUCTION_EGRESS_IP = "20.233.220.125";
    private static final Pattern STRICT_IPV4_OR_HOST_CIDR = Pattern.compile(
            "^(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}(?:/32)?$"
    );

    public OzoneConnectAllowlistPolicy {
        Objects.requireNonNull(environment, "environment is required");
        allowedEgressIps = normalizeIpSet(allowedEgressIps, "allowedEgressIps");
        temporaryTesterIps = normalizeIpSet(temporaryTesterIps, "temporaryTesterIps");
        trustedEdgePrincipals = normalizeStrings(trustedEdgePrincipals);
        pinnedApiHubCertificateSubjects = normalizeStrings(pinnedApiHubCertificateSubjects);
        pinnedApiHubJwtSubjects = normalizeStrings(pinnedApiHubJwtSubjects);
        protectedPathPrefixes = normalizeStrings(protectedPathPrefixes);
        if (maxAuditReturnItems < 1 || maxAuditReturnItems > 500) {
            throw new IllegalArgumentException("maxAuditReturnItems must be between 1 and 500");
        }
        if (enabled && allowedEgressIps.isEmpty()) {
            throw new IllegalArgumentException("allowedEgressIps must not be empty when Ozone Connect allowlist is enabled");
        }
        if (enabled && environment == OzoneConnectEnvironment.PRODUCTION
                && allowedEgressIps.contains(NEBRAS_PRE_PRODUCTION_EGRESS_IP)
                && !allowedEgressIps.contains(NEBRAS_PRODUCTION_EGRESS_IP)) {
            throw new IllegalArgumentException(
                    "PRODUCTION Ozone Connect allowlist must include published API Hub egress IP " + NEBRAS_PRODUCTION_EGRESS_IP
            );
        }
        if (enabled && environment == OzoneConnectEnvironment.PRE_PRODUCTION
                && allowedEgressIps.contains(NEBRAS_PRODUCTION_EGRESS_IP)
                && !allowedEgressIps.contains(NEBRAS_PRE_PRODUCTION_EGRESS_IP)) {
            throw new IllegalArgumentException(
                    "PRE_PRODUCTION Ozone Connect allowlist must include published API Hub egress IP " + NEBRAS_PRE_PRODUCTION_EGRESS_IP
            );
        }
    }

    public boolean isValidHostIp(String ip) {
        return isStrictHostIpv4(ip);
    }

    public static boolean isStrictHostIpv4(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        if ("0.0.0.0".equals(trimmed) || "0.0.0.0/32".equals(trimmed) || "255.255.255.255".equals(trimmed)) {
            return false;
        }
        return STRICT_IPV4_OR_HOST_CIDR.matcher(trimmed).matches();
    }

    public static String normalizeHostIpv4(String raw) {
        if (!isStrictHostIpv4(raw)) {
            throw new IllegalArgumentException("Invalid or non-host IPv4 address in allowlist: " + raw);
        }
        String trimmed = raw.trim();
        return trimmed.endsWith("/32") ? trimmed.substring(0, trimmed.length() - 3) : trimmed;
    }

    public boolean coversPath(String requestPath) {
        if (requestPath == null || requestPath.isBlank()) {
            return false;
        }
        String clean = requestPath.trim();
        for (String prefix : protectedPathPrefixes) {
            if (clean.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public boolean isAllowlistedSourceIp(String realSourceIp) {
        if (realSourceIp == null || realSourceIp.isBlank()) {
            return false;
        }
        String candidate = stripHostPrefix(realSourceIp.trim());
        return allowedEgressIps.contains(candidate) || temporaryTesterIps.contains(candidate);
    }

    public boolean isPrimaryApiHubEgressIp(String realSourceIp) {
        if (realSourceIp == null || realSourceIp.isBlank()) {
            return false;
        }
        return allowedEgressIps.contains(stripHostPrefix(realSourceIp.trim()));
    }

    public boolean isTemporaryTesterIp(String realSourceIp) {
        if (realSourceIp == null || realSourceIp.isBlank()) {
            return false;
        }
        return temporaryTesterIps.contains(stripHostPrefix(realSourceIp.trim()));
    }

    public boolean isTrustedEdgePrincipal(String edgePrincipal) {
        if (trustedEdgePrincipals.isEmpty()) {
            return edgePrincipal != null && !edgePrincipal.isBlank();
        }
        return edgePrincipal != null && trustedEdgePrincipals.contains(edgePrincipal.trim());
    }

    public boolean matchesPinnedApiHubIdentity(String certificateSubject, String jwtSubjectOrClientId) {
        if (!requireApiHubPinning) {
            return true;
        }
        boolean certMatches = matchesSubjectAllowlist(certificateSubject, pinnedApiHubCertificateSubjects);
        boolean jwtMatches = matchesSubjectAllowlist(jwtSubjectOrClientId, pinnedApiHubJwtSubjects);
        if (!pinnedApiHubCertificateSubjects.isEmpty() && certMatches) {
            return true;
        }
        return pinnedApiHubCertificateSubjects.isEmpty() && !pinnedApiHubJwtSubjects.isEmpty() && jwtMatches;
    }

    private static boolean matchesSubjectAllowlist(String actual, Set<String> allowlist) {
        if (actual == null || actual.isBlank() || allowlist.isEmpty()) {
            return false;
        }
        String normalizedActual = canonicalDn(actual);
        for (String expected : allowlist) {
            if (normalizedActual.equals(canonicalDn(expected))) {
                return true;
            }
        }
        return false;
    }

    private static String canonicalDn(String value) {
        return value.trim().replaceAll("\\s*,\\s*", ",").toLowerCase(Locale.ROOT);
    }

    private static String stripHostPrefix(String ip) {
        return ip.endsWith("/32") ? ip.substring(0, ip.length() - 3) : ip;
    }

    private static Set<String> normalizeIpSet(Set<String> rawSet, String fieldName) {
        if (rawSet == null || rawSet.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String entry : rawSet) {
            if (entry == null || entry.isBlank()) {
                throw new IllegalArgumentException(fieldName + " must not contain blank entries");
            }
            normalized.add(normalizeHostIpv4(entry));
        }
        return Set.copyOf(normalized);
    }

    private static Set<String> normalizeStrings(Set<String> rawSet) {
        if (rawSet == null || rawSet.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String entry : rawSet) {
            if (entry != null && !entry.isBlank()) {
                normalized.add(entry.trim());
            }
        }
        return Set.copyOf(normalized);
    }
}
