package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pillar 9 (Developer Experience): Self-service TPP Sandbox, API product catalogue,
 * FAPI 2.0 simulator endpoints, and RFC 9457 / OPF standardized error responses.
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
    public ResponseEntity<?> simulateFapi2Handshake(
            @RequestBody Map<String, String> req,
            @RequestHeader(value = "X-FAPI-Interaction-ID", required = false) String interactionId
    ) {
        String clientId = req == null ? null : req.get("clientId");
        if (clientId == null || clientId.isBlank()) {
            ProblemDetail pd = OpfErrorEnvelope.toProblemDetail(
                    HttpStatus.BAD_REQUEST,
                    "invalid-sandbox-request",
                    "Invalid Sandbox Request",
                    "OPF-PORTAL-400",
                    "clientId is required for sandbox simulation",
                    interactionId
            );
            return ResponseEntity.badRequest().body(pd);
        }
        return ResponseEntity.ok(fapi2Service.buildSandboxPkceDescriptor(clientId.trim()));
    }

    public ResponseEntity<?> simulateFapi2Handshake(Map<String, String> req) {
        return simulateFapi2Handshake(req, null);
    }

    @GetMapping("/openapi")
    public Map<String, Object> sandboxOpenApiMeta() {
        return Map.of(
                "openapi", "3.1.0",
                "title", "OPF V4 Party & Consent API",
                "versions", new String[]{"v1 (deprecated, sunset 2027-06-30)", "v4 (current)"},
                "specPath", "/docs/openapi/party-data-v4.yaml");
    }

    @GetMapping("/catalogue")
    public Map<String, Object> developerCatalogue() {
        return Map.of(
                "openapi", "3.1.0",
                "onboardingStates", List.of("DRAFT", "SUBMITTED", "REQUIRES_REVIEW", "PROVISIONED", "SUSPENDED"),
                "deprecationPolicy", Map.of(
                        "header", "Sunset",
                        "minimumNoticeDays", 180,
                        "currentVersion", "v4",
                        "v1SunsetDate", "2027-06-30"
                ),
                "products", List.of(
                        Map.of(
                                "name", "Open Finance AISP Accounts",
                                "routeName", "open-finance-aisp-route",
                                "path", "/open-banking/v3.1/aisp/accounts",
                                "audience", "opf-openfinance-api",
                                "quotaPerMinute", 60,
                                "lifecycle", "ACTIVE"
                        ),
                        Map.of(
                                "name", "Developer Portal TPP Onboarding",
                                "routeName", "developer-portal-tpp-route",
                                "path", "/souq/tpps",
                                "audience", "opf-developer-api",
                                "quotaPerMinute", 30,
                                "lifecycle", "ACTIVE"
                        ),
                        Map.of(
                                "name", "Developer Sandbox FAPI2 Simulator",
                                "routeName", "developer-portal-sandbox-route",
                                "path", "/portal/sandbox",
                                "audience", "opf-developer-api",
                                "quotaPerMinute", 60,
                                "lifecycle", "ACTIVE"
                        )
                )
        );
    }

    @GetMapping("/conformance")
    public Map<String, Object> alTareqConformanceProfile() {
        return Map.of(
                "harness", "AlTareqConformanceHarness",
                "fapiProfile", "FAPI-2.0-Security-Profile",
                "specReleases", List.of("R2", "v2.1", "v2.2"),
                "journeys", List.of("OF-J1", "OF-J2", "OF-J3", "OF-J4", "OF-J5"),
                "conformanceSuites", List.of("OF-J1", "OF-J2-REVOKE", "OF-J2", "OF-J3", "OF-J4", "OF-J5"),
                "manifest", "regression/MVP-3.manifest",
                "timestamp", Instant.now().toString());
    }
}
