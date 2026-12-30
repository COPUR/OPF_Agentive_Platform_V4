package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

class DeveloperPortalSandboxControllerTest {
    private final DeveloperPortalSandboxController controller =
            new DeveloperPortalSandboxController(new Fapi2JarmAndJweService());

    @Test
    void simulatesFapi2PkceAndRejectsBlankClientWithRfc9457() {
        var ok = controller.simulateFapi2Handshake(Map.of("clientId", "tpp-sandbox-01"));
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        @SuppressWarnings("unchecked")
        Map<String, String> body = (Map<String, String>) ok.getBody();
        assertEquals("S256", body.get("codeChallengeMethod"));
        assertEquals("jwt", body.get("responseMode"));

        var bad = controller.simulateFapi2Handshake(Map.of("clientId", " "));
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatusCode());
        ProblemDetail pd = assertInstanceOf(ProblemDetail.class, bad.getBody());
        assertEquals("Invalid Sandbox Request", pd.getTitle());
        assertEquals("OPF-PORTAL-400", pd.getProperties().get("errorCode"));
        assertNotNull(pd.getProperties().get("correlationId"));
        assertTrue(controller.sandboxStatus().containsKey("fapiProfile"));
        assertEquals("3.1.0", controller.sandboxOpenApiMeta().get("openapi"));
    }

    @Test
    void publishesDeveloperCatalogueWithQuotasLifecycleAndSafeErrorEnvelope() {
        Map<String, Object> catalogue = controller.developerCatalogue();
        assertEquals("3.1.0", catalogue.get("openapi"));
        assertNotNull(catalogue.get("onboardingStates"));
        assertNotNull(catalogue.get("deprecationPolicy"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> products = (List<Map<String, Object>>) catalogue.get("products");
        assertTrue(products.size() >= 3);
        assertTrue(products.stream().allMatch(p ->
                p.containsKey("routeName")
                        && p.containsKey("audience")
                        && p.containsKey("quotaPerMinute")
                        && p.containsKey("lifecycle")));

        OpfErrorEnvelope safeInternal = OpfErrorEnvelope.sanitizeUnexpected(
                "corr-123",
                new RuntimeException("java.lang.NullPointerException: db password=secret at SQL linha 12"),
                Instant.parse("2026-12-12T00:00:00Z")
        );
        assertEquals(500, safeInternal.status());
        assertEquals("OPF-GATEWAY-500", safeInternal.errorCode());
        assertEquals("corr-123", safeInternal.correlationId());
        assertFalse(safeInternal.detail().contains("secret"));
        assertFalse(safeInternal.detail().contains("NullPointerException"));

        Map<String, Object> conformance = controller.alTareqConformanceProfile();
        assertEquals("FAPI-2.0-Security-Profile", conformance.get("fapiProfile"));
        assertEquals(List.of("OF-J1", "OF-J2", "OF-J3", "OF-J4", "OF-J5"), conformance.get("journeys"));
    }
}
