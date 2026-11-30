package com.xbank.opf.party.infrastructure.config.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces:
 * - Pillar 5 (Maintainability & Evolvability): RFC 8594 Deprecation/Sunset headers on /v1/ routes
 * - Pillar 7 (Observability): X-Request-ID and W3C traceparent correlation headers on every response
 */
@Component
public class ApiSunsetAndDeprecationFilter extends OncePerRequestFilter {
    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    public static final String TRACEPARENT_HEADER = "traceparent";
    public static final String SUNSET_DATE_HTTP = "Wed, 30 Jun 2027 23:59:59 GMT";
    private static final SecureRandom RNG = new SecureRandom();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String requestId = request.getHeader(REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        String traceparent = request.getHeader(TRACEPARENT_HEADER);
        if (traceparent == null || traceparent.isBlank()) {
            traceparent = generateTraceparent();
        }
        response.setHeader(REQUEST_ID_HEADER, requestId);
        response.setHeader(TRACEPARENT_HEADER, traceparent);

        String uri = request.getRequestURI();
        if (uri != null && uri.contains("/v1/")) {
            response.setHeader("Deprecation", "true");
            response.setHeader("Sunset", SUNSET_DATE_HTTP);
            response.addHeader("Link", "</portal/sandbox/openapi>; rel=\"sunset\"");
        }
        filterChain.doFilter(request, response);
    }

    private static String generateTraceparent() {
        byte[] trace = new byte[16];
        byte[] span = new byte[8];
        RNG.nextBytes(trace);
        RNG.nextBytes(span);
        return "00-" + hex(trace) + "-" + hex(span) + "-01";
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
