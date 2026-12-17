package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.DashboardTelemetryService;
import com.xbank.opf.party.application.service.TrustFrameworkDcrService;
import com.xbank.opf.party.domain.model.TrustFrameworkRole;
import com.xbank.opf.party.infrastructure.adapter.in.web.DashboardTelemetryController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.DryRunSoftwareStatementVerifierAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryDashboardTelemetryAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-36 (OF-DASH-UI / P1-23): Executable end-to-end journey test proving
 * Open Finance operational KPIs (consent volume, revocation rate, TPP onboarding
 * funnel, payment telemetry, dispute count, API conformance status) and P1-23 CI
 * Test Health tile through FAPI 2.0 / JWT / mTLS security filters.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-DASH-UI")})
@WebMvcTest(controllers = {DashboardTelemetryController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryTppApplicationRepository.class,
        InMemoryVrpRepositoryAdapter.class,
        InMemoryTrustFrameworkRepositoryAdapter.class,
        DryRunSoftwareStatementVerifierAdapter.class,
        InMemoryDashboardTelemetryAdapter.class,
        Opf36DashboardTelemetryJourneyTest.DashboardJourneyConfig.class
})
class Opf36DashboardTelemetryJourneyTest {

    @TestConfiguration
    static class DashboardJourneyConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        TrustFrameworkDcrService trustFrameworkDcrService(
                InMemoryTrustFrameworkRepositoryAdapter repository,
                DryRunSoftwareStatementVerifierAdapter ssaVerifier
        ) {
            return new TrustFrameworkDcrService(repository, ssaVerifier, 50, true);
        }

        @Bean
        DashboardTelemetryService dashboardTelemetryService(InMemoryDashboardTelemetryAdapter telemetryAdapter) {
            return new DashboardTelemetryService(telemetryAdapter, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-opf36-dashboard-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentManagementService consentManagementService;

    @Autowired
    private TrustFrameworkDcrService trustFrameworkDcrService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOfDashUiSummaryAndP123TestHealthJourneyThroughSecurityChain() throws Exception {
        String opsInternalToken = "ops-dash-internal";
        String sandboxReaderToken = "tpp-dash-reader";

        given(jwtDecoder.decode(opsInternalToken)).willReturn(Jwt.withTokenValue(opsInternalToken)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "ci-publisher-1")
                .claim("aud", List.of("opf-internal-api"))
                .claim("identity_type", "INTERNAL_OPERATOR")
                .claim("scope", "internal:consent.manage")
                .claim("azp", "ci-telemetry-runner")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode(sandboxReaderToken)).willReturn(Jwt.withTokenValue(sandboxReaderToken)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "dash-ui-user-1")
                .claim("aud", List.of("opf-developer-api"))
                .claim("identity_type", "TPP")
                .claim("scope", "portal:tpp.apply")
                .claim("azp", "frontend-x-bank-souq")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        // Seed live consent & Trust Framework participant + DCR client
        consentManagementService.createConsent("accounts balances", java.time.Duration.ofMinutes(15));
        var participant = trustFrameworkDcrService.registerParticipant(
                "Al Etihad Dash TPP", "AE-ADGM", "dir-dash-1",
                Set.of(TrustFrameworkRole.BDSP), "https://dash.tpp.example/jwks.json");
        trustFrameworkDcrService.registerDynamicClient(
                "idem-dash-dcr-1",
                "ssa-v1:" + participant.participantId() + ":sw-d1:BDSP:VALID",
                "Dash UI Consumer",
                Set.of(TrustFrameworkRole.BDSP),
                Set.of("accounts:read"),
                List.of("https://dash.tpp.example/cb"),
                "00-dash-trace-01");

        // 1. Publish P1-23 CI test health summary through internal endpoint
        mockMvc.perform(post("/internal/sca/dashboard/test-health")
                        .header("Authorization", "Bearer " + opsInternalToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "lastCiResult": "PASS",
                                  "measuredCoveragePct": 90.86,
                                  "unitTestsCount": 140,
                                  "integrationTestsCount": 33,
                                  "regressionTestsCount": 62,
                                  "flakyTests": [],
                                  "manifest": "regression/MVP-3.manifest"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastCiResult").value("PASS"))
                .andExpect(jsonPath("$.measuredCoveragePct").value(90.86))
                .andExpect(jsonPath("$.unitTestsCount").value(140))
                .andExpect(jsonPath("$.regressionTestsCount").value(62));

        // 2. TPP token cannot write internal test-health summary (403)
        mockMvc.perform(post("/internal/sca/dashboard/test-health")
                        .header("Authorization", "Bearer " + sandboxReaderToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "lastCiResult": "FAIL",
                                  "measuredCoveragePct": 10.0,
                                  "unitTestsCount": 1,
                                  "integrationTestsCount": 0,
                                  "regressionTestsCount": 0,
                                  "flakyTests": [],
                                  "manifest": "regression/MVP-3.manifest"
                                }
                                """))
                .andExpect(status().isForbidden());

        // 3. Read OPF-36 summary KPIs + API conformance status
        mockMvc.perform(get("/portal/sandbox/dashboard/summary")
                        .header("Authorization", "Bearer " + sandboxReaderToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalConsents").value(1))
                .andExpect(jsonPath("$.activeDcrClients").value(1))
                .andExpect(jsonPath("$.conformanceStatus").value("PASS"))
                .andExpect(jsonPath("$.conformanceJourneys[0]").value("OF-J1"))
                .andExpect(jsonPath("$.disputeCount").value(0));

        // 4. Read P1-23 CI test health tile
        mockMvc.perform(get("/portal/sandbox/test-health")
                        .header("Authorization", "Bearer " + sandboxReaderToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastCiResult").value("PASS"))
                .andExpect(jsonPath("$.measuredCoveragePct").value(90.86))
                .andExpect(jsonPath("$.flakyTests").isArray());
    }
}
