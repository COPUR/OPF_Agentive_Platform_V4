package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.AmlFraudMonitoringService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAmlFraudMonitoringAdapter;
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
import org.springframework.test.web.servlet.MvcResult;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-73")})
@WebMvcTest(controllers = {AmlFraudMonitoringController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryAmlFraudMonitoringAdapter.class,
        AmlFraudMonitoringControllerWebMvcTest.AmlFraudWebTestConfig.class
})
class AmlFraudMonitoringControllerWebMvcTest {

    @TestConfiguration
    static class AmlFraudWebTestConfig {
        @Bean
        AmlFraudMonitoringService amlFraudMonitoringService(
                InMemoryAmlFraudMonitoringAdapter adapter,
                PartyModuleProperties properties
        ) {
            return new PartyCapacityConfig().amlFraudMonitoringService(adapter, properties);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-73-webmvc-cert".getBytes(StandardCharsets.UTF_8));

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
    void evaluatesTppRiskIndicatorsHoldsHighRiskPaymentEnforcesOperatorRbacAndExposesAuditTrail() throws Exception {
        given(jwtDecoder.decode("tpp-pisp"))
                .willReturn(buildToken("tpp-pisp", "opf-open-finance-api", "TPP", "openfinance:payments"));
        given(jwtDecoder.decode("compliance-op"))
                .willReturn(buildToken("compliance-op", "opf-internal-api", "INTERNAL_OPERATOR", "internal:aml.review"));
        given(jwtDecoder.decode("fte-user"))
                .willReturn(buildToken("fte-user", "opf-internal-api", "AGENT_FTE", "internal:aml.review"));

        String highRiskPayload = """
                {
                  "paymentId": "pay-web-73-1",
                  "consentId": "cns-web-73-1",
                  "creditorAccount": "AE070331234567890123456",
                  "amount": 15000.00,
                  "currency": "AED",
                  "riskIndicators": {
                    "deviceFingerprint": "fp-web-999",
                    "psuIpAddress": "198.51.100.88",
                    "geoLocationCountry": "AE",
                    "channel": "MOBILE_APP",
                    "tppRiskScore": 65,
                    "velocityAnomaly": true,
                    "newBeneficiary": true,
                    "highRiskJurisdiction": false,
                    "accountTakeoverSuspected": false,
                    "sanctionsWatchlistHit": false,
                    "customerSessionAgeSeconds": 25
                  }
                }
                """;

        // 1. Unauthenticated -> 401
        mockMvc.perform(post("/open-banking/v3.1/pisp/risk-assessments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(highRiskPayload))
                .andExpect(status().isUnauthorized());

        // 2. TPP evaluates payment risk indicators -> 201 Created, HELD_STEP_UP_AUTH, settlementPermitted=false, X-Hot-Path-Io-Ops=1
        MvcResult created = mockMvc.perform(post("/open-banking/v3.1/pisp/risk-assessments")
                        .header("Authorization", "Bearer tpp-pisp")
                        .header("Idempotency-Key", "idem-web-73-1")
                        .header("X-FAPI-Interaction-ID", "fapi-73-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(highRiskPayload))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Hot-Path-Io-Ops", "1"))
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.state").value("HELD_STEP_UP_AUTH"))
                .andExpect(jsonPath("$.settlementPermitted").value(false))
                .andExpect(jsonPath("$.stepUpRequired").value(true))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andReturn();

        String body = created.getResponse().getContentAsString();
        String assessmentId = body.replaceAll(".*\"assessmentId\":\"([^\"]+)\".*", "$1");

        // 3. Idempotent replay -> 200 OK, idempotentReplay=true
        mockMvc.perform(post("/open-banking/v3.1/pisp/risk-assessments")
                        .header("Authorization", "Bearer tpp-pisp")
                        .header("Idempotency-Key", "idem-web-73-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(highRiskPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assessmentId").value(assessmentId))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 4. Missing body -> 400 Bad Request
        mockMvc.perform(post("/open-banking/v3.1/pisp/risk-assessments")
                        .header("Authorization", "Bearer tpp-pisp")
                        .header("Idempotency-Key", "idem-web-empty")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RISK_INDICATORS"));

        // 5. Non-operator roles refused on respond & audit trail -> 403 Forbidden
        mockMvc.perform(post("/internal/sca/aml-fraud/assessments/" + assessmentId + "/respond")
                        .header("Authorization", "Bearer fte-user")
                        .header("Idempotency-Key", "idem-resp-unauth")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "action": "COMPLETE_STEP_UP", "reason": "FTE_NOT_ALLOWED" }
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/portal/aml-fraud/audit-trail/" + assessmentId)
                        .header("Authorization", "Bearer tpp-pisp")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isForbidden());

        // 6. Authorised INTERNAL_OPERATOR completes step-up -> CLEARED_AFTER_RESPONSE + verified audit trail
        mockMvc.perform(post("/internal/sca/aml-fraud/assessments/" + assessmentId + "/respond")
                        .header("Authorization", "Bearer compliance-op")
                        .header("Idempotency-Key", "idem-resp-ok-1")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "action": "COMPLETE_STEP_UP", "reason": "SCA_VERIFIED" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLEARED_AFTER_RESPONSE"))
                .andExpect(jsonPath("$.settlementPermitted").value(true));

        mockMvc.perform(get("/portal/aml-fraud/audit-trail/" + assessmentId)
                        .header("Authorization", "Bearer compliance-op")
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Audit-Chain-Hash"))
                .andExpect(jsonPath("$.chainVerified").value(true))
                .andExpect(jsonPath("$.count").value(3));
    }
}
