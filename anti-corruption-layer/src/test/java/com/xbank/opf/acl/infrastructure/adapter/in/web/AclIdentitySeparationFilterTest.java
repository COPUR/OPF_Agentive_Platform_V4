package com.xbank.opf.acl.infrastructure.adapter.in.web;

import tools.jackson.databind.ObjectMapper;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryResult;
import com.xbank.opf.acl.application.port.in.ProviderEntitlementResult;
import com.xbank.opf.acl.application.port.in.ProviderLoanResult;
import com.xbank.opf.acl.application.port.in.ProviderRiskResult;
import com.xbank.opf.acl.application.service.ProviderPaymentService;
import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.model.AclIdentityFamily;
import com.xbank.opf.acl.domain.model.AclSliceStatus;
import com.xbank.opf.acl.domain.model.ProviderAccount;
import com.xbank.opf.acl.infrastructure.adapter.out.BaaSProviderPaymentAdapter;
import com.xbank.opf.acl.infrastructure.adapter.out.StructuredAclAuditAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AclIdentitySeparationFilterTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    private final AclIdentitySeparationFilter filter = new AclIdentitySeparationFilter(
            new ObjectMapper(),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(
                    new ProviderAccountAclController(command -> {
                        ProviderAccount account = ProviderAccount.currentAccount(
                                command.accountId(), "baas-" + command.accountId(), "AED", NOW
                        );
                        return ProviderAccountQueryResult.permitted(account, AclEvidenceEvent.permitted(command, "BAAS", "ok"));
                    }),
                    new ProviderPaymentAclController(new ProviderPaymentService(
                            new BaaSProviderPaymentAdapter(Clock.fixed(NOW, ZoneOffset.UTC)),
                            new StructuredAclAuditAdapter()
                    )),
                    new ProviderEntitlementAclController(cmd -> new ProviderEntitlementResult(
                            AclSliceStatus.PERMITTED, cmd.subjectId(), "RETAIL", java.util.List.of("accounts"), null, "ok", null)),
                    new ProviderRiskAclController(cmd -> new ProviderRiskResult(
                            AclSliceStatus.PERMITTED, cmd.subjectOrAccountId(), 15, "LOW", null, "ok", null)),
                    new ProviderLoanAclController(cmd -> new ProviderLoanResult(
                            AclSliceStatus.PERMITTED, cmd.loanId(), "PERSONAL", BigDecimal.TEN, "AED", null, "ok", null))
            )
            .addFilters(filter)
            .build();

    @Test
    void enforcesIdentitySeparationOnAccountAndPaymentAclEndpoints() throws Exception {
        // Missing credentials -> 401
        mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                        .header("x-consent-id", "CONS-1")
                        .header("x-tpp-id", "TPP-1")
                        .header("x-fapi-interaction-id", "INT-1")
                        .header("traceparent", "00-abc-def-01"))
                .andExpect(status().isUnauthorized());

        // External TPP and CUSTOMER identities are forbidden from direct ACL calls -> 403
        for (String externalFamily : new String[]{"TPP", "CUSTOMER"}) {
            mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                            .header("Authorization", "Bearer " + jwt(externalFamily, "opf-internal-api", NOW.plusSeconds(300)))
                            .header("x-consent-id", "CONS-1")
                            .header("x-tpp-id", "TPP-1")
                            .header("x-fapi-interaction-id", "INT-1")
                            .header("traceparent", "00-abc-def-01"))
                    .andExpect(status().isForbidden());
        }

        // LFI, INTERNAL_OPERATOR, and AGENT_FTE are permitted -> 200
        for (AclIdentityFamily allowed : new AclIdentityFamily[]{
                AclIdentityFamily.LFI, AclIdentityFamily.INTERNAL_OPERATOR, AclIdentityFamily.AGENT_FTE}) {
            MvcResult result = mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                            .header("Authorization", "Bearer " + jwt(allowed.name(), "opf-internal-api", NOW.plusSeconds(300)))
                            .header(AclIdentitySeparationFilter.IDENTITY_TYPE_HEADER, allowed.name())
                            .header("x-consent-id", "CONS-1")
                            .header("x-tpp-id", "TPP-1")
                            .header("x-fapi-interaction-id", "INT-1")
                            .header("traceparent", "00-abc-def-01"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertEquals(allowed, result.getRequest().getAttribute(AclIdentitySeparationFilter.VERIFIED_IDENTITY_ATTRIBUTE));
        }

        // Payment submission allowed for LFI -> 201, denied for TPP -> 403
        String paymentBody = "{\"paymentId\":\"pay-1\",\"sourceAccountId\":\"ACC-1\",\"destinationIban\":\"AE070331234567890123456\",\"amount\":10.00,\"currency\":\"AED\"}";
        mockMvc.perform(post("/internal/acl/v4/provider/payments")
                        .header("Authorization", "Bearer " + jwt("LFI", "opf-internal-api", NOW.plusSeconds(300)))
                        .header("x-idempotency-key", "idem-1")
                        .header("x-consent-id", "CONS-1")
                        .header("x-tpp-id", "TPP-1")
                        .header("x-fapi-interaction-id", "INT-1")
                        .header("traceparent", "00-abc-def-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/internal/acl/v4/provider/payments")
                        .header("Authorization", "Bearer " + jwt("TPP", "opf-internal-api", NOW.plusSeconds(300)))
                        .header("x-idempotency-key", "idem-2")
                        .header("x-consent-id", "CONS-1")
                        .header("x-tpp-id", "TPP-1")
                        .header("x-fapi-interaction-id", "INT-1")
                        .header("traceparent", "00-abc-def-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody))
                .andExpect(status().isForbidden());
    }

    @Test
    void blocksHeaderSpoofingAudienceMismatchExpiredTokensAndUnknownHeaders() throws Exception {
        // Spoofed LFI header on TPP JWT -> 403
        mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                        .header("Authorization", "Bearer " + jwt("TPP", "opf-internal-api", NOW.plusSeconds(300)))
                        .header(AclIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "LFI")
                        .header("x-consent-id", "CONS-1")
                        .header("x-tpp-id", "TPP-1")
                        .header("x-fapi-interaction-id", "INT-1")
                        .header("traceparent", "00-abc-def-01"))
                .andExpect(status().isForbidden());

        // Audience mismatch -> 403
        mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                        .header("Authorization", "Bearer " + jwt("LFI", "opf-open-finance-api", NOW.plusSeconds(300)))
                        .header("x-consent-id", "CONS-1")
                        .header("x-tpp-id", "TPP-1")
                        .header("x-fapi-interaction-id", "INT-1")
                        .header("traceparent", "00-abc-def-01"))
                .andExpect(status().isForbidden());

        // Expired token -> 401
        mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                        .header("Authorization", "Bearer " + jwt("LFI", "opf-internal-api", NOW.minusSeconds(5))))
                .andExpect(status().isUnauthorized());

        // Unknown header value -> 403
        mockMvc.perform(get("/internal/acl/v4/provider/accounts/ACC-1")
                        .header(AclIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "ROGUE"))
                .andExpect(status().isForbidden());

        // Non-ACL route bypasses filter
        mockMvc.perform(get("/actuator/health")).andExpect(status().isNotFound());

        assertEquals(java.util.Optional.of(AclIdentityFamily.INTERNAL_OPERATOR), AclIdentityFamily.parse("internal-operator"));
        assertTrue(AclIdentityFamily.parse("").isEmpty());
    }

    @Test
    void enforcesIdentitySeparationAcrossEntitlementRiskAndLoanAclControllers() throws Exception {
        String lfiJwt = jwt("LFI", "opf-internal-api", NOW.plusSeconds(300));
        String tppJwt = jwt("TPP", "opf-internal-api", NOW.plusSeconds(300));

        // Entitlements: 401 anon, 403 TPP, 200 LFI
        mockMvc.perform(get("/internal/acl/v4/provider/entitlements/SUB-1")
                        .header("x-consent-id", "C1").header("x-tpp-id", "T1")
                        .header("x-fapi-interaction-id", "I1").header("traceparent", "00-a-b-01"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/acl/v4/provider/entitlements/SUB-1")
                        .header("Authorization", "Bearer " + tppJwt)
                        .header("x-consent-id", "C1").header("x-tpp-id", "T1")
                        .header("x-fapi-interaction-id", "I1").header("traceparent", "00-a-b-01"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/internal/acl/v4/provider/entitlements/SUB-1")
                        .header("Authorization", "Bearer " + lfiJwt)
                        .header("x-consent-id", "C1").header("x-tpp-id", "T1")
                        .header("x-fapi-interaction-id", "I1").header("traceparent", "00-a-b-01"))
                .andExpect(status().isOk());

        // Risk: 401 anon, 403 TPP, 200 LFI
        String riskBody = "{\"subjectOrAccountId\":\"ACC-1\",\"requestedAmount\":10.0,\"currency\":\"AED\",\"consentId\":\"C1\",\"tppId\":\"T1\",\"interactionId\":\"I1\",\"traceId\":\"00-a-b-01\",\"epoch\":1}";
        mockMvc.perform(post("/internal/acl/v4/provider/risk/evaluate")
                        .contentType(MediaType.APPLICATION_JSON).content(riskBody))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/internal/acl/v4/provider/risk/evaluate")
                        .header("Authorization", "Bearer " + tppJwt)
                        .contentType(MediaType.APPLICATION_JSON).content(riskBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/internal/acl/v4/provider/risk/evaluate")
                        .header("Authorization", "Bearer " + lfiJwt)
                        .contentType(MediaType.APPLICATION_JSON).content(riskBody))
                .andExpect(status().isOk());

        // Loans: 401 anon, 403 TPP, 200 LFI
        mockMvc.perform(get("/internal/acl/v4/provider/loans/LN-1")
                        .header("x-consent-id", "C1").header("x-tpp-id", "T1")
                        .header("x-fapi-interaction-id", "I1").header("traceparent", "00-a-b-01"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/acl/v4/provider/loans/LN-1")
                        .header("Authorization", "Bearer " + tppJwt)
                        .header("x-consent-id", "C1").header("x-tpp-id", "T1")
                        .header("x-fapi-interaction-id", "I1").header("traceparent", "00-a-b-01"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/internal/acl/v4/provider/loans/LN-1")
                        .header("Authorization", "Bearer " + lfiJwt)
                        .header("x-consent-id", "C1").header("x-tpp-id", "T1")
                        .header("x-fapi-interaction-id", "I1").header("traceparent", "00-a-b-01"))
                .andExpect(status().isOk());
    }

    private static String jwt(String identityType, String audience, Instant exp) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String body = String.format(
                "{\"sub\":\"svc-1\",\"opf_identity_type\":\"%s\",\"aud\":\"%s\",\"exp\":%d}",
                identityType, audience, exp.getEpochSecond()
        );
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(body.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }
}
