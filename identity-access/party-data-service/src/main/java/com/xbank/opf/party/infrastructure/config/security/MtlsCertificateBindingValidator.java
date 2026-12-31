package com.xbank.opf.party.infrastructure.config.security;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Validates RFC 8705 OAuth 2.0 Mutual-TLS Client-Certificate-Bound Access Tokens
 * ({@code cnf.x5t#S256}) at the Kong API Gateway and Istio service-mesh boundary.
 */
public class MtlsCertificateBindingValidator {
    public static final String CLIENT_CERT_THUMBPRINT_HEADER = "X-Client-Cert-Thumbprint";
    public static final String FORWARDED_CLIENT_CERT_HEADER = "X-Forwarded-Client-Cert";
    public static final String SSL_CLIENT_CERT_HEADER = "X-SSL-Client-Cert";
    public static final String X509_REQUEST_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";

    private static final Base64.Encoder B64U = Base64.getUrlEncoder().withoutPadding();

    private final Set<String> allowedMeshSpiffePrincipals;
    private final Clock clock;

    public MtlsCertificateBindingValidator(Set<String> allowedMeshSpiffePrincipals) {
        this(allowedMeshSpiffePrincipals, Clock.systemUTC());
    }

    public MtlsCertificateBindingValidator(Set<String> allowedMeshSpiffePrincipals, Clock clock) {
        this.allowedMeshSpiffePrincipals = allowedMeshSpiffePrincipals == null
                ? Set.of()
                : Set.copyOf(allowedMeshSpiffePrincipals);
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    public boolean hasPresentedCertificate(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        Object attr = request.getAttribute(X509_REQUEST_ATTRIBUTE);
        if (attr instanceof X509Certificate[] certs && certs.length > 0 && certs[0] != null) {
            return true;
        }
        return isPresent(request.getHeader(CLIENT_CERT_THUMBPRINT_HEADER))
                || isPresent(request.getHeader(FORWARDED_CLIENT_CERT_HEADER))
                || isPresent(request.getHeader(SSL_CLIENT_CERT_HEADER));
    }

    public MtlsValidationResult validateRequest(HttpServletRequest request, Jwt jwt) {
        if (request == null) {
            throw new MtlsValidationException("MTLS_CERT_MISSING", "HTTP request is required for mTLS verification");
        }
        String expectedThumbprint = extractExpectedCnfThumbprint(jwt);
        PresentedCertificate presented = extractPresentedCertificate(request);
        if (!constantTimeEquals(presented.thumbprint(), expectedThumbprint)) {
            throw new MtlsValidationException(
                    "MTLS_THUMBPRINT_MISMATCH",
                    "Presented mTLS client certificate thumbprint does not match JWT cnf.x5t#S256"
            );
        }
        return new MtlsValidationResult(presented.thumbprint(), presented.source(), presented.peerPrincipal());
    }

    public static String computeX5tS256(X509Certificate certificate) {
        if (certificate == null) {
            throw new IllegalArgumentException("X509Certificate is required");
        }
        try {
            return computeX5tS256(certificate.getEncoded());
        } catch (CertificateEncodingException ex) {
            throw new MtlsValidationException("MTLS_CERT_MALFORMED", "Unable to encode X.509 certificate", ex);
        }
    }

    public static String computeX5tS256(byte[] derEncodedCertificate) {
        if (derEncodedCertificate == null || derEncodedCertificate.length == 0) {
            throw new IllegalArgumentException("DER certificate bytes are required");
        }
        try {
            byte[] sha256 = MessageDigest.getInstance("SHA-256").digest(derEncodedCertificate);
            return B64U.encodeToString(sha256);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    public static String hexSha256ToX5tS256(String hexSha256) {
        if (hexSha256 == null) {
            throw new MtlsValidationException("MTLS_CERT_MALFORMED", "XFCC Hash value is missing");
        }
        String clean = hexSha256.trim().replace(":", "");
        if (clean.length() != 64 || !clean.matches("[0-9a-fA-F]{64}")) {
            throw new MtlsValidationException("MTLS_CERT_MALFORMED", "XFCC Hash must be a 64-character SHA-256 hex digest");
        }
        byte[] digestBytes = HexFormat.of().parseHex(clean.toLowerCase(Locale.ROOT));
        return B64U.encodeToString(digestBytes);
    }

    private String extractExpectedCnfThumbprint(Jwt jwt) {
        if (jwt == null) {
            throw new MtlsValidationException("MTLS_CNF_MISSING", "JWT is required for mTLS binding verification");
        }
        Object confirmation = jwt.getClaim("cnf");
        if (confirmation instanceof Map<?, ?> cnfMap) {
            Object raw = cnfMap.get("x5t#S256");
            if (raw instanceof String value && !value.isBlank()) {
                return value.trim();
            }
        }
        throw new MtlsValidationException(
                "MTLS_CNF_MISSING",
                "JWT cnf.x5t#S256 confirmation claim is required for RFC 8705 mTLS binding"
        );
    }

    private PresentedCertificate extractPresentedCertificate(HttpServletRequest request) {
        Object attr = request.getAttribute(X509_REQUEST_ATTRIBUTE);
        if (attr instanceof X509Certificate[] certs && certs.length > 0 && certs[0] != null) {
            X509Certificate leaf = certs[0];
            verifyValidity(leaf);
            String subject = leaf.getSubjectX500Principal() != null
                    ? leaf.getSubjectX500Principal().getName()
                    : "";
            return new PresentedCertificate(computeX5tS256(leaf), "SERVLET_X509", subject);
        }

        String directThumbprint = request.getHeader(CLIENT_CERT_THUMBPRINT_HEADER);
        if (isPresent(directThumbprint)) {
            String trimmed = directThumbprint.trim();
            if (!trimmed.matches("[A-Za-z0-9_-]{32,128}")) {
                throw new MtlsValidationException(
                        "MTLS_CERT_MALFORMED",
                        "X-Client-Cert-Thumbprint must be a valid base64url SHA-256 thumbprint"
                );
            }
            return new PresentedCertificate(trimmed, CLIENT_CERT_THUMBPRINT_HEADER, "kong-mtls-gateway");
        }

        String xfcc = request.getHeader(FORWARDED_CLIENT_CERT_HEADER);
        if (isPresent(xfcc)) {
            return parseEnvoyXfccHeader(xfcc);
        }

        String pemHeader = request.getHeader(SSL_CLIENT_CERT_HEADER);
        if (isPresent(pemHeader)) {
            X509Certificate cert = parsePemCertificate(pemHeader);
            verifyValidity(cert);
            String subject = cert.getSubjectX500Principal() != null
                    ? cert.getSubjectX500Principal().getName()
                    : "";
            return new PresentedCertificate(computeX5tS256(cert), SSL_CLIENT_CERT_HEADER, subject);
        }

        throw new MtlsValidationException(
                "MTLS_CERT_MISSING",
                "Mutual-TLS client certificate or gateway thumbprint header is required"
        );
    }

    private PresentedCertificate parseEnvoyXfccHeader(String xfccHeader) {
        // Envoy may comma-separate multiple hop elements; inspect the first (peer) element outside quoted DN values.
        String firstElement = splitFirstUnquotedElement(xfccHeader);
        Map<String, String> fields = new LinkedHashMap<>();
        for (String part : firstElement.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0 && eq < part.length() - 1) {
                String key = part.substring(0, eq).trim();
                String val = unquote(part.substring(eq + 1).trim());
                fields.put(key, val);
            }
        }

        String uri = fields.get("URI");
        if (!allowedMeshSpiffePrincipals.isEmpty()) {
            if (!isPresent(uri) || !allowedMeshSpiffePrincipals.contains(uri)) {
                throw new MtlsValidationException(
                        "MTLS_SPIFFE_UNTRUSTED",
                        "Istio XFCC peer SPIFFE URI is missing or not in allowed mesh principals"
                );
            }
        }

        String hash = fields.get("Hash");
        if (!isPresent(hash)) {
            throw new MtlsValidationException(
                    "MTLS_CERT_MALFORMED",
                    "Istio X-Forwarded-Client-Cert header is missing Hash field"
            );
        }

        String thumbprint = (hash.length() == 64 && hash.matches("[0-9a-fA-F]{64}"))
                ? hexSha256ToX5tS256(hash)
                : hash;
        String principal = isPresent(uri) ? uri : fields.getOrDefault("Subject", "istio-mesh-peer");
        return new PresentedCertificate(thumbprint, FORWARDED_CLIENT_CERT_HEADER, principal);
    }

    private X509Certificate parsePemCertificate(String rawHeader) {
        try {
            String decoded = rawHeader.contains("%")
                    ? URLDecoder.decode(rawHeader, StandardCharsets.UTF_8)
                    : rawHeader;
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            try (ByteArrayInputStream in = new ByteArrayInputStream(decoded.getBytes(StandardCharsets.UTF_8))) {
                return (X509Certificate) factory.generateCertificate(in);
            }
        } catch (CertificateException | IllegalArgumentException | java.io.IOException ex) {
            throw new MtlsValidationException("MTLS_CERT_MALFORMED", "Unable to parse X-SSL-Client-Cert PEM certificate", ex);
        }
    }

    private void verifyValidity(X509Certificate cert) {
        Instant now = Instant.now(clock);
        Date notAfter = cert.getNotAfter();
        Date notBefore = cert.getNotBefore();
        if (notAfter != null && now.isAfter(notAfter.toInstant())) {
            throw new MtlsValidationException("MTLS_CERT_EXPIRED", "Client X.509 certificate has expired");
        }
        if (notBefore != null && now.isBefore(notBefore.toInstant())) {
            throw new MtlsValidationException("MTLS_CERT_NOT_YET_VALID", "Client X.509 certificate is not yet valid");
        }
    }

    private static String splitFirstUnquotedElement(String header) {
        boolean inQuotes = false;
        for (int i = 0; i < header.length(); i++) {
            char ch = header.charAt(i);
            if (ch == '"' && (i == 0 || header.charAt(i - 1) != '\\')) {
                inQuotes = !inQuotes;
            } else if (ch == ',' && !inQuotes) {
                return header.substring(0, i).trim();
            }
        }
        return header.trim();
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }

    private record PresentedCertificate(String thumbprint, String source, String peerPrincipal) {
    }

    public record MtlsValidationResult(String thumbprint, String source, String peerPrincipal) {
    }

    public static class MtlsValidationException extends RuntimeException {
        private final String errorCode;

        public MtlsValidationException(String errorCode, String message) {
            super(message);
            this.errorCode = errorCode;
        }

        public MtlsValidationException(String errorCode, String message, Throwable cause) {
            super(message, cause);
            this.errorCode = errorCode;
        }

        public String getErrorCode() {
            return errorCode;
        }
    }
}
