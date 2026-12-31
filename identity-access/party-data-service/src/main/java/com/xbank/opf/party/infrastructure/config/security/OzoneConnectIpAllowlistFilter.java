package com.xbank.opf.party.infrastructure.config.security;

import com.xbank.opf.party.application.port.in.EvaluateOzoneConnectNetworkPolicyUseCase;
import com.xbank.opf.party.domain.model.OzoneConnectAccessContext;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDecision;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDeniedException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Edge security filter registered ahead of bearer-token authentication in {@link ApiSecurityConfig}
 * to enforce Nebras mandatory API Hub egress IP allowlisting on the real source socket address
 * ({@code request.getRemoteAddr()}), never trusting {@code X-Forwarded-For} or {@code X-Real-IP} (OPF-141).
 */
public class OzoneConnectIpAllowlistFilter extends OncePerRequestFilter {

    public static final String ALLOWLIST_AUDIT_HASH_HEADER = "X-Ozone-Allowlist-Audit-Hash";
    public static final String EDGE_GATEWAY_VERIFIED_HEADER = "X-Edge-Gateway-Verified";
    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final ObjectProvider<EvaluateOzoneConnectNetworkPolicyUseCase> policyUseCaseProvider;

    public OzoneConnectIpAllowlistFilter(
            ObjectProvider<EvaluateOzoneConnectNetworkPolicyUseCase> policyUseCaseProvider
    ) {
        this.policyUseCaseProvider = policyUseCaseProvider;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        EvaluateOzoneConnectNetworkPolicyUseCase useCase = policyUseCaseProvider.getIfAvailable();
        String uri = request.getRequestURI();
        if (useCase == null || !useCase.isProtectedOzoneConnectPath(uri)) {
            filterChain.doFilter(request, response);
            return;
        }

        EdgeCertificateMetadata certMeta = extractCertificateAndEdgeMetadata(request);
        OzoneConnectAccessContext context = new OzoneConnectAccessContext(
                request.getRemoteAddr(),
                request.getHeader("X-Forwarded-For"),
                request.getHeader("X-Real-IP"),
                request.getMethod(),
                uri,
                certMeta.mtlsPresented(),
                certMeta.certificateSubject(),
                null,
                certMeta.edgeVerified(),
                certMeta.edgePrincipal(),
                request.getHeader(INTERACTION_HEADER)
        );

        try {
            OzoneConnectAccessDecision decision = useCase.evaluateAccess(context);
            response.setHeader(ALLOWLIST_AUDIT_HASH_HEADER, decision.auditHash());
            filterChain.doFilter(request, response);
        } catch (OzoneConnectAccessDeniedException ex) {
            response.setStatus(ex.httpStatus());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setHeader(ALLOWLIST_AUDIT_HASH_HEADER, ex.auditHash());
            String json = "{\"code\":\"" + escapeJson(ex.reasonCode())
                    + "\",\"message\":\"" + escapeJson(ex.getMessage())
                    + "\",\"auditId\":\"" + escapeJson(ex.auditId())
                    + "\",\"auditSequence\":" + ex.auditSequence()
                    + ",\"auditHash\":\"" + escapeJson(ex.auditHash()) + "\"}";
            response.getWriter().write(json);
        }
    }

    static EdgeCertificateMetadata extractCertificateAndEdgeMetadata(HttpServletRequest request) {
        Object x509Attr = request.getAttribute(MtlsCertificateBindingValidator.X509_REQUEST_ATTRIBUTE);
        boolean hasX509 = x509Attr instanceof X509Certificate[] certs && certs.length > 0 && certs[0] != null;
        String x509Subject = "";
        if (hasX509) {
            X509Certificate leaf = ((X509Certificate[]) x509Attr)[0];
            if (leaf.getSubjectX500Principal() != null) {
                x509Subject = leaf.getSubjectX500Principal().getName();
            }
        }

        String xfcc = request.getHeader(MtlsCertificateBindingValidator.FORWARDED_CLIENT_CERT_HEADER);
        String thumbHeader = request.getHeader(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER);
        String pemHeader = request.getHeader(MtlsCertificateBindingValidator.SSL_CLIENT_CERT_HEADER);
        String edgeHeader = request.getHeader(EDGE_GATEWAY_VERIFIED_HEADER);

        Map<String, String> xfccFields = parseXfcc(xfcc);
        String spiffeUri = xfccFields.getOrDefault("URI", "");
        String xfccSubject = xfccFields.getOrDefault("Subject", x509Subject);
        boolean hasXfccCert = isPresent(xfccFields.get("Hash")) || isPresent(xfcc);
        boolean mtlsPresented = hasX509 || isPresent(thumbHeader) || hasXfccCert || isPresent(pemHeader);

        boolean edgeVerified = isPresent(spiffeUri) || isPresent(thumbHeader) || isPresent(edgeHeader);
        String edgePrincipal = isPresent(spiffeUri) ? spiffeUri : (isPresent(edgeHeader) ? edgeHeader.trim() : "");

        return new EdgeCertificateMetadata(mtlsPresented, xfccSubject, edgeVerified, edgePrincipal);
    }

    private static Map<String, String> parseXfcc(String xfccHeader) {
        if (!isPresent(xfccHeader)) {
            return Map.of();
        }
        String first = splitFirstUnquotedElement(xfccHeader);
        Map<String, String> fields = new LinkedHashMap<>();
        for (String part : first.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0 && eq < part.length() - 1) {
                String k = part.substring(0, eq).trim();
                String v = unquote(part.substring(eq + 1).trim());
                fields.put(k, v);
            }
        }
        return fields;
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

    private static String unquote(String val) {
        if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
            return val.substring(1, val.length() - 1);
        }
        return val;
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static String escapeJson(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    record EdgeCertificateMetadata(
            boolean mtlsPresented,
            String certificateSubject,
            boolean edgeVerified,
            String edgePrincipal
    ) {
    }
}
