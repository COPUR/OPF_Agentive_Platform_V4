package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pillar 9 (Developer Experience): Self-service TPP Sandbox & FAPI 2.0 simulator endpoints
 * with RFC 9457 ProblemDetail error responses.
 */
@RestController
@RequestMapping("/portal/sandbox")
public class DeveloperPortalSandboxController {
    private final Fapi2JarmAndJweService fapi2Service;

    public DeveloperPortalSandboxController(Fapi2JarmAndJweService fapi2Service) {
        this.fapi2Service = fapi2Service;
    }

    @GetMapping("/status")
    public Map<String, Object> sandboxStatus() {
        return Map.of(
                "portal", "OPF V4 Developer Sandbox",
                "fapiProfile", "FAPI-2.0-Security-Profile",
                "supportedFeatures", new String[]{"DPoP-RFC9449", "PKCE-S256", "JARM-RS256", "JWE-A256GCM", "RFC9457-Errors", "RFC8594-Sunset"},
                "timestamp", Instant.now().toString());
    }

    @PostMapping("/tokens/simulate")
    public ResponseEntity<?> simulateFapi2Handshake(@RequestBody Map<String, String> req) {
        String clientId = req == null ? null : req.get("clientId");
        if (clientId == null || clientId.isBlank()) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "clientId is required for sandbox simulation");
            pd.setType(URI.create("https://opf.xbank.internal/problems/invalid-sandbox-request"));
            pd.setTitle("Invalid Sandbox Request");
            return ResponseEntity.badRequest().body(pd);
        }
        return ResponseEntity.ok(fapi2Service.buildSandboxPkceDescriptor(clientId.trim()));
    }

    @GetMapping("/openapi")
    public Map<String, Object> sandboxOpenApiMeta() {
        return Map.of(
                "openapi", "3.1.0",
                "title", "OPF V4 Party & Consent API",
                "versions", new String[]{"v1 (deprecated, sunset 2027-06-30)", "v4 (current)"},
                "specPath", "/docs/openapi/party-data-v4.yaml");
    }
}
