package com.xbank.opf.mediator.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class UnsolicitedTenantHeaderFilterTest {

    private final UnsolicitedTenantHeaderFilter filter = new UnsolicitedTenantHeaderFilter();

    @Test
    void rejectsUnsolicitedTenantHeaderWith403() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/internal/health");
        req.addHeader("X-Tenant-Id", "tenant-spoof");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = (r, s) -> {
            throw new AssertionError("Filter chain must not proceed on unsolicited X-Tenant-Id");
        };

        filter.doFilter(req, res, chain);
        assertEquals(403, res.getStatus());
    }

    @Test
    void allowsRequestWithoutTenantHeader() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/internal/health");
        MockHttpServletResponse res = new MockHttpServletResponse();
        final boolean[] proceeded = {false};
        FilterChain chain = (r, s) -> proceeded[0] = true;

        filter.doFilter(req, res, chain);
        assertEquals(200, res.getStatus());
        assertEquals(true, proceeded[0]);
    }
}
