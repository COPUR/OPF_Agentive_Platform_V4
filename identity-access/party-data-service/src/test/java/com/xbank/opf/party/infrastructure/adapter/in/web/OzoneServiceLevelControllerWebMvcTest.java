package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.OzoneServiceLevelMonitorService;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryOzoneSloMonitoringAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-75")})
@WebMvcTest(controllers = {OzoneServiceLevelController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryOzoneSloMonitoringAdapter.class,
        OzoneServiceLevelControllerWebMvcTest.OzoneSloWebTestConfig.class
})
class OzoneServiceLevelControllerWebMvcTest {

    @TestConfiguration
    static class OzoneSloWebTestConfig {
        @Bean
        OzoneServiceLevelMonitorService ozoneServiceLevelMonitorService(
                InMemoryOzoneSloMonitoringAdapter adapter,
                PartyModuleProperties properties
        ) {
            return new PartyCapacityConfig().ozoneServiceLevelMonitorService(adapter, properties);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-75-webmvc-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private Jwt buildToken(String tokenValue, String audience, String identityType, String scope) {
        return Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "sub-" + tokenValue)
                .claim("aud", List.of(audience))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("azp", "azp-" + tokenValue)
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }

    @Test
    void recordsSyntheticAndLiveSamplesEnforcesRbacAndAutoRollsBackActiveReleaseOnBreach() throws Exception {
        given(jwtDecoder.decode("probe-writer"))
                .willReturn(buildToken("probe-writer", "opf-internal-api", "LFI", "internal:slo.write"));
        given(jwtDecoder.decode("ops-admin"))
                .willReturn(buildToken("ops-admin", "opf-internal-api", "INTERNAL_OPERATOR", "internal:slo.read"));
        given(jwtDecoder.decode("tpp-user"))
                .willReturn(buildToken("tpp-user", "opf-developer-api", "TPP", "portal:tpp.apply"));
        given(jwtDecoder.decode("fte-user"))
                .willReturn(buildToken("fte-user", "opf-internal-api", "AGENT_FTE", "internal:slo.read"));

        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/portal/ozone-slo/report"))
                .andExpect(status().isUnauthorized());

        // 2. Non-operator roles refused on stage control and SLO report -> 403
        mockMvc.perform(get("/portal/ozone-slo/report")
                        .header("Authorization", "Bearer tpp-user")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/internal/sca/ozone-slo/report")
                        .header("Authorization", "Bearer fte-user")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden());

        // 3. Authorised operator starts staged rollout at STAGE_1_PCT
        mockMvc.perform(post("/internal/sca/ozone-slo/releases/stage")
                        .header("Authorization", "Bearer ops-admin")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "idem-web-stage-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "releaseId": "rel-web-75-v1",
                                  "targetStage": "STAGE_1_PCT"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.releaseId").value("rel-web-75-v1"))
                .andExpect(jsonPath("$.stage").value("STAGE_1_PCT"))
                .andExpect(jsonPath("$.featureFlagEnabled").value(true));

        // 4. Probe writer ingests breaching sample (503, 990 ms, invalid data quality) + duplicate replay
        String samplePayload = """
                {
                  "sampleId": "smp-web-75-1",
                  "endpoint": "GET /hello-mtls",
                  "trafficSource": "SYNTHETIC",
                  "statusCode": 503,
                  "responseTimeMs": 990,
                  "dataQualityValid": false,
                  "releaseId": "rel-web-75-v1"
                }
                """;

        mockMvc.perform(post("/internal/sca/ozone-slo/samples")
                        .header("Authorization", "Bearer probe-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(samplePayload))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-Hot-Path-Queries", "0"))
                .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post("/internal/sca/ozone-slo/samples")
                        .header("Authorization", "Bearer probe-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(samplePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        // 5. Invalid payload & missing body -> 400
        mockMvc.perform(post("/internal/sca/ozone-slo/samples")
                        .header("Authorization", "Bearer probe-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OZONE_SAMPLE"));

        // 6. Operator evaluates SLO report -> breach detected, alert raised, rollout automatically ROLLED_BACK
        mockMvc.perform(get("/portal/ozone-slo/report")
                        .header("Authorization", "Bearer ops-admin")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .header("Idempotency-Key", "eval-web-75-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallCompliant").value(false))
                .andExpect(jsonPath("$.totalSamples").value(1))
                .andExpect(jsonPath("$.syntheticSamples").value(1))
                .andExpect(jsonPath("$.rolloutState.stage").value("ROLLED_BACK"))
                .andExpect(jsonPath("$.rolloutState.featureFlagEnabled").value(false))
                .andExpect(jsonPath("$.alertsRaised[0].severity").value("CRITICAL"))
                .andExpect(jsonPath("$.alertsRaised[0].automaticRollbackTriggered").value(true));
    }
}
