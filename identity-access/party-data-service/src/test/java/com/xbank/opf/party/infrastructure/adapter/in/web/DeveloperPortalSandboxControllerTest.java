package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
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
        assertTrue(controller.sandboxStatus().containsKey("fapiProfile"));
        assertEquals("3.1.0", controller.sandboxOpenApiMeta().get("openapi"));
    }
}
