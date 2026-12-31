package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.ApiUsageMeteringService;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryAsyncApiUsageMeteringAdapter;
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

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-74")})
@WebMvcTest(controllers = {ApiUsageMeteringController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryAsyncApiUsageMeteringAdapter.class,
        ApiUsageMeteringControllerWebMvcTest.MeteringWebTestConfig.class
})
class ApiUsageMeteringControllerWebMvcTest {

    @TestConfiguration
    static class MeteringWebTestConfig {
        @Bean
        ApiUsageMeteringService apiUsageMeteringService(
                InMemoryAsyncApiUsageMeteringAdapter adapter,
                PartyModuleProperties properties
        ) {
            return new PartyCapacityConfig().apiUsageMeteringService(adapter, properties);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-74-webmvc-cert".getBytes(StandardCharsets.UTF_8));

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
    void metersCompletedCallsIdempotentlyAndExposesReportsOnlyToAuthorisedOperators() throws Exception {
        given(jwtDecoder.decode("hub-writer"))
                .willReturn(buildToken("hub-writer", "opf-internal-api", "LFI", "internal:metering.write"));
        given(jwtDecoder.decode("ops-reader"))
                .willReturn(buildToken("ops-reader", "opf-internal-api", "INTERNAL_OPERATOR", "internal:metering.read"));
        given(jwtDecoder.decode("tpp-caller"))
                .willReturn(buildToken("tpp-caller", "opf-developer-api", "TPP", "portal:tpp.apply"));
        given(jwtDecoder.decode("fte-caller"))
                .willReturn(buildToken("fte-caller", "opf-internal-api", "AGENT_FTE", "internal:metering.read"));
        given(jwtDecoder.decode("ops-wrong-scope"))
                .willReturn(buildToken("ops-wrong-scope", "opf-internal-api", "INTERNAL_OPERATOR", "internal:consent.manage"));

        String payload = """
                {
                  "eventId": "evt-web-74-1",
                  "tppId": "tpp-souq-01",
                  "endpoint": "POST /open-banking/v3.1/pisp/payments",
                  "billingPeriod": "2026-12",
                  "statusCode": 201,
                  "latencyMs": 17
                }
                """;

        // 1. Unauthenticated ingestion -> 401
        mockMvc.perform(post("/internal/sca/metering/calls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        // 2. TPP role cannot ingest metering events -> 403
        mockMvc.perform(post("/internal/sca/metering/calls")
                        .header("Authorization", "Bearer tpp-caller")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());

        // 3. Authorised LFI/Hub writer ingests completed call -> 202 Accepted, X-Hot-Path-Queries: 0
        mockMvc.perform(post("/internal/sca/metering/calls")
                        .header("Authorization", "Bearer hub-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-Hot-Path-Queries", "0"))
                .andExpect(jsonPath("$.eventId").value("evt-web-74-1"))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.hotPathQueryCount").value(0));

        // 4. Duplicate eventId replay -> 200 OK, duplicate=true, no double count
        mockMvc.perform(post("/internal/sca/metering/calls")
                        .header("Authorization", "Bearer hub-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Hot-Path-Queries", "0"))
                .andExpect(jsonPath("$.duplicate").value(true));

        // 5. Invalid payload -> 400 Bad Request
        mockMvc.perform(post("/internal/sca/metering/calls")
                        .header("Authorization", "Bearer hub-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "",
                                  "tppId": "tpp-souq-01",
                                  "endpoint": "POST /open-banking/v3.1/pisp/payments",
                                  "billingPeriod": "2026-99",
                                  "statusCode": 200,
                                  "latencyMs": 5
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_METERING_EVENT"));

        // 6. Missing body -> 400 Bad Request
        mockMvc.perform(post("/internal/sca/metering/calls")
                        .header("Authorization", "Bearer hub-writer")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_METERING_EVENT"));

        // 7. Non-operator roles & wrong scopes refused on billing report -> 403 Forbidden
        mockMvc.perform(get("/portal/metering/reports")
                        .param("billingPeriod", "2026-12")
                        .header("Authorization", "Bearer tpp-caller")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/portal/metering/reports")
                        .param("billingPeriod", "2026-12")
                        .header("Authorization", "Bearer fte-caller")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/internal/sca/metering/reports")
                        .param("billingPeriod", "2026-12")
                        .header("Authorization", "Bearer ops-wrong-scope")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden());

        // 8. Authorised INTERNAL_OPERATOR reads billing period report -> 200 OK with AED fee breakdown
        mockMvc.perform(get("/portal/metering/reports")
                        .param("billingPeriod", "2026-12")
                        .param("tppId", "tpp-souq-01")
                        .header("Authorization", "Bearer ops-reader")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.billingPeriod").value("2026-12"))
                .andExpect(jsonPath("$.currency").value("AED"))
                .andExpect(jsonPath("$.reportState").value("BOOKED"))
                .andExpect(jsonPath("$.totalCallsAcrossTpps").value(1))
                .andExpect(jsonPath("$.totalBillableCallsAcrossTpps").value(1))
                .andExpect(jsonPath("$.totalFeesAed").value(500.25))
                .andExpect(jsonPath("$.tppSummaries[0].tppId").value("tpp-souq-01"))
                .andExpect(jsonPath("$.tppSummaries[0].endpoints[0].endpoint").value("POST /open-banking/v3.1/pisp/payments"));
    }
}
