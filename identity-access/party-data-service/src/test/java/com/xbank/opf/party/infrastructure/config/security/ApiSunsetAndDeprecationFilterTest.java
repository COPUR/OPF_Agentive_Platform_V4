package com.xbank.opf.party.infrastructure.config.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiSunsetAndDeprecationFilterTest {
    private final ApiSunsetAndDeprecationFilter filter = new ApiSunsetAndDeprecationFilter();

    @Test
    void v1RouteReceivesRfc8594SunsetHeadersAndCorrelationIds() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/party/profile");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());

        assertEquals("true", res.getHeader("Deprecation"));
        assertEquals(ApiSunsetAndDeprecationFilter.SUNSET_DATE_HTTP, res.getHeader("Sunset"));
        assertTrue(res.getHeader("Link").contains("rel=\"sunset\""));
        assertNotNull(res.getHeader("X-Request-ID"));
        assertTrue(res.getHeader("traceparent").startsWith("00-"));
    }

    @Test
    void v4RoutePreservesCallerHeadersWithoutDeprecation() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v4/party/profile");
        req.addHeader("X-Request-ID", "req-custom-77");
        req.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());

        assertNull(res.getHeader("Deprecation"));
        assertEquals("req-custom-77", res.getHeader("X-Request-ID"));
        assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", res.getHeader("traceparent"));
    }
}
