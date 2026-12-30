package com.xbank.opf.mediator.infrastructure.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * RULE-SEC-11: Fail-closed guard rejecting unsolicited X-Tenant-Id headers in single-tenant mediator-layer
 * and clearing thread-local tenant context in finally.
 */
@Component
public class UnsolicitedTenantHeaderFilter extends OncePerRequestFilter {

    private static final ThreadLocal<String> TENANT_CONTEXT = new ThreadLocal<>();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        try {
            String tenantHeader = request.getHeader("X-Tenant-Id");
            if (tenantHeader != null && !tenantHeader.isBlank()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Unsolicited X-Tenant-Id header rejected");
                return;
            }
            filterChain.doFilter(request, response);
        } finally {
            TENANT_CONTEXT.remove();
        }
    }
}
