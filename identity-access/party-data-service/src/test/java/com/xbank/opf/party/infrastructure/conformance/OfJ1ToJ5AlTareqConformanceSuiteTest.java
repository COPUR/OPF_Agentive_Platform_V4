package com.xbank.opf.party.infrastructure.conformance;

import com.xbank.opf.party.application.service.AispDataService;
import com.xbank.opf.party.application.service.BulkPayrollService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.FxRemittanceService;
import com.xbank.opf.party.application.service.InsuranceOrchestrationService;
import com.xbank.opf.party.application.service.TppProvisioningService;
import com.xbank.opf.party.application.service.VrpBillingService;
import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.infrastructure.adapter.in.web.AispDataSharingController;
import com.xbank.opf.party.infrastructure.adapter.in.web.BulkPayrollController;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.DeveloperPortalSandboxController;
import com.xbank.opf.party.infrastructure.adapter.in.web.FxRemittanceController;
import com.xbank.opf.party.infrastructure.adapter.in.web.InsuranceController;
import com.xbank.opf.party.infrastructure.adapter.in.web.TppProvisioningController;
import com.xbank.opf.party.infrastructure.adapter.in.web.VrpBillingController;
import com.xbank.opf.party.infrastructure.adapter.out.idp.LocalIdpClientProvisioningAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBulkBatchRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConfirmationOfPayeeAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryFxRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryInsuranceRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.AesGcmInsurancePayloadCipherAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.Fapi2JarmAndJweService;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-37 (pairs with OPF-31): End-to-end OF-J1..J5 executable journey suite through the
 * Al Tareq conformance & buddy-testing harness + Layer 2 burst benchmark in CI.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("conformance"), @Tag("OPF-37")})
@WebMvcTest(controllers = {
        ConsentController.class,
        TppProvisioningController.class,
        DeveloperPortalSandboxController.class,
        AispDataSharingController.class,
        VrpBillingController.class,
        BulkPayrollController.class,
        InsuranceController.class,
        FxRemittanceController.class
})
@Import({
        ApiSecurityConfig.class,
        Fapi2JarmAndJweService.class,
        TppProvisioningService.class,
        LocalIdpClientProvisioningAdapter.class,
        InMemoryTppApplicationRepository.class,
        InMemoryConsentRepository.class,
        InMemoryAispDataAdapter.class,
        InMemoryVrpRepositoryAdapter.class,
        InMemoryBulkBatchRepositoryAdapter.class,
        InMemoryConfirmationOfPayeeAdapter.class,
        InMemoryInsuranceRepositoryAdapter.class,
        AesGcmInsurancePayloadCipherAdapter.class,
        InMemoryFxRepositoryAdapter.class,
        OfJ1ToJ5AlTareqConformanceSuiteTest.ConformanceBeans.class
})
class OfJ1ToJ5AlTareqConformanceSuiteTest {

    @TestConfiguration
    static class ConformanceBeans {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        AispDataService aispDataService(ConsentManagementService consent, InMemoryAispDataAdapter aisp) {
            return new AispDataService(consent, aisp, 50);
        }

        @Bean
        VrpBillingService vrpBillingService(ConsentManagementService consent, InMemoryVrpRepositoryAdapter vrp) {
            return new VrpBillingService(consent, vrp, 50, true);
        }

        @Bean
        BulkPayrollService bulkPayrollService(
                ConsentManagementService consent,
                InMemoryBulkBatchRepositoryAdapter bulk,
                InMemoryConfirmationOfPayeeAdapter cop
        ) {
            return new BulkPayrollService(consent, bulk, cop, 50, true);
        }

        @Bean
        InsuranceOrchestrationService insuranceOrchestrationService(
                ConsentManagementService consent,
                InMemoryInsuranceRepositoryAdapter ins,
                AesGcmInsurancePayloadCipherAdapter cipher
        ) {
            return new InsuranceOrchestrationService(consent, ins, cipher, 50, true);
        }

        @Bean
        FxRemittanceService fxRemittanceService(ConsentManagementService consent, InMemoryFxRepositoryAdapter fx) {
            return new FxRemittanceService(consent, fx,
                    new BigDecimal("50000.00"), new BigDecimal("250000.00"), 50, true);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesAllOfJ1ToJ5ConformanceJourneysAndSandboxProfileInCi() throws Exception {
        AlTareqConformanceHarness harness = new AlTareqConformanceHarness(
                mockMvc, jwtDecoder, "opf-conformance-harness-cert");

        String sandboxToken = harness.issueJwt("tok-conf-sbx", "tpp-conf", "TPP", "opf-developer-api", "portal:tpp.apply");
        String operator1 = harness.issueJwt("tok-conf-op1", "ops-conf-1", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage");
        String operator2 = harness.issueJwt("tok-conf-op2", "ops-conf-2", "INTERNAL_OPERATOR", "opf-internal-api", "internal:consent.manage");
        String customer = harness.issueJwt("tok-conf-cust", "cust-conf-1", "CUSTOMER", "opf-internal-api", "internal:consent.manage");
        String agentFte = harness.issueJwt("tok-conf-fte", "agent-conf-1", "AGENT_FTE", "opf-internal-api", "internal:consent.manage");
        String tppAisp = harness.issueJwt("tok-conf-aisp", "tpp-conf", "TPP", "opf-open-finance-api", "openfinance:accounts.read");
        String tppPisp = harness.issueJwt("tok-conf-pisp", "tpp-conf", "TPP", "opf-open-finance-api", "openfinance:payments");
        String tppIns = harness.issueJwt("tok-conf-ins", "tpp-conf", "TPP", "opf-open-finance-api", "openfinance:insurance");
        String tppFx = harness.issueJwt("tok-conf-fx", "tpp-conf", "TPP", "opf-open-finance-api", "openfinance:fx");

        // 0. Conformance profile endpoint (OPF-31 / OPF-37) + Local O3 PAR/ClientAssertion/PII prep (OPF-142)
        mockMvc.perform(get("/portal/sandbox/conformance")
                        .header("Authorization", "Bearer " + sandboxToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, harness.thumbprint()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fapiProfile").value("FAPI-2.0-Security-Profile"))
                .andExpect(jsonPath("$.journeys.length()").value(5))
                .andExpect(jsonPath("$.specReleases.length()").value(3));

        var localO3Bundle = harness.prepareLocalO3ParAndClientAssertion(
                "v2.2-rc2",
                "al-tareq-client-1",
                "cns-conf-local-o3",
                "AE070331234567890123456",
                "Al Tareq Conformance Operator",
                "Al Tareq Sandbox Merchant LLC"
        );
        assertThat(localO3Bundle.encryptedPiiJwe().split("\\.", -1)).hasSize(5);
        assertThat(localO3Bundle.parRequestObjectJwt().split("\\.")).hasSize(3);
        assertThat(localO3Bundle.clientAssertionJwt().split("\\.")).hasSize(3);

        // 1. OF-J1 (Onboarding + AIS + instant revocation)
        String aisConsent = harness.createAndAuthoriseConsent(operator1, customer, "accounts balances transactions");
        JsonNode accounts = harness.getTpp(tppAisp, "/open-banking/v3.1/aisp/accounts", aisConsent, 200);
        assertThat(accounts.path("Data").path("Account").size()).isPositive();
        harness.revokeConsent(operator1, aisConsent);
        harness.getTpp(tppAisp, "/open-banking/v3.1/aisp/accounts", aisConsent, 409);

        // 2. OF-J2 (VRP mandate + recurring payment + instant revocation)
        String payConsent = harness.createAndAuthoriseConsent(operator1, customer, "payments");
        harness.postTpp(tppPisp, "/open-banking/v3.1/vrp/mandates", payConsent, null,
                "{\"maxSinglePaymentAmount\":500,\"periodicLimitAmount\":2000,\"currency\":\"AED\",\"creditorAllowList\":[\"DEWA\"]}",
                201);
        JsonNode vrpPay = harness.postTpp(tppPisp, "/open-banking/v3.1/vrp/payments", payConsent, "conf-vrp-1",
                "{\"creditorId\":\"DEWA\",\"billReference\":\"BILL-CONF-1\",\"amount\":200.00,\"currency\":\"AED\"}",
                201);
        assertThat(vrpPay.path("status").asText()).isEqualTo("SETTLED");

        // 3. OF-J3 (Bulk payroll SHA-256 hash + CoP + dual operator approval + settle)
        List<BulkPaymentItem> bulkItems = List.of(
                BulkPaymentItem.of("E-CONF-1", "Amina Al Mansoori", "AE070331234567890123456", new BigDecimal("5000.00"), "AED"));
        String bulkHash = BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.PAIN_001, "CONF-BATCH-1", bulkItems);
        JsonNode preparedBatch = harness.postTpp(tppPisp, "/open-banking/v3.1/bulk/batches", payConsent, "conf-bulk-1",
                "{\"batchReference\":\"CONF-BATCH-1\",\"fileFormat\":\"PAIN_001\",\"declaredFileHash\":\"%s\",\"items\":[{\"itemId\":\"E-CONF-1\",\"creditorName\":\"Amina Al Mansoori\",\"creditorIban\":\"AE070331234567890123456\",\"amount\":5000.00,\"currency\":\"AED\"}]}"
                        .formatted(bulkHash),
                201);
        String batchId = preparedBatch.path("batchId").asText();
        harness.postTpp(tppPisp, "/open-banking/v3.1/bulk/batches/" + batchId + "/cop-check", payConsent, null, null, 200);
        mockMvc.perform(post("/internal/sca/bulk/batches/{batchId}/approvals", batchId)
                        .header("Authorization", "Bearer " + operator1)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, harness.thumbprint()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/internal/sca/bulk/batches/{batchId}/approvals", batchId)
                        .header("Authorization", "Bearer " + operator2)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, harness.thumbprint()))
                .andExpect(status().isOk());
        JsonNode executedBatch = harness.postTpp(tppPisp, "/open-banking/v3.1/bulk/batches/" + batchId + "/execute",
                payConsent, null, null, 200);
        assertThat(executedBatch.path("status").asText()).isEqualTo("EXECUTED");

        // 4. OF-J4 (Insurance JWE policies + quote + human accept + webhook issuance)
        String insConsent = harness.createAndAuthoriseConsent(operator1, customer, "insurance");
        JsonNode insPolicies = harness.getTpp(tppIns, "/open-banking/v3.1/insurance/policies", insConsent, 200);
        assertThat(insPolicies.path("items").get(0).path("premiumDataJwe").asText().split("\\.")).hasSize(5);
        JsonNode quoteReq = harness.postTpp(tppIns, "/open-banking/v3.1/insurance/quotes", insConsent, "conf-ins-1",
                "{\"sector\":\"MOTOR\",\"coverageDetails\":\"Comprehensive\",\"sumInsured\":90000,\"currency\":\"AED\",\"lfiIds\":[\"LFI-SUKOON\",\"LFI-ADNIC\"]}",
                201);
        String quoteReqId = quoteReq.path("quoteRequestId").asText();
        String bestQuoteId = quoteReq.path("bestQuoteId").asText();
        mockMvc.perform(post("/internal/sca/insurance/quotes/{id}/accept", quoteReqId)
                        .header("Authorization", "Bearer " + agentFte)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, harness.thumbprint())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quoteId\":\"%s\"}".formatted(bestQuoteId)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/internal/sca/insurance/quotes/{id}/accept", quoteReqId)
                        .header("Authorization", "Bearer " + customer)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, harness.thumbprint())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quoteId\":\"%s\"}".formatted(bestQuoteId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUOTE_ACCEPTED"));
        mockMvc.perform(post("/internal/sca/insurance/webhooks/issuance")
                        .header("Authorization", "Bearer " + operator1)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, harness.thumbprint())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":\"evt-conf-1\",\"quoteRequestId\":\"%s\",\"issuedPolicyNumber\":\"POL-CONF-1\"}"
                                .formatted(quoteReqId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));

        // 5. OF-J5 + Layer 2 multi-iteration burst check (25 iterations across FX quotes/remittances)
        String fxConsent = harness.createAndAuthoriseConsent(operator1, customer, "fx");
        JsonNode onboarded = harness.postTpp(tppFx, "/open-banking/v3.1/fx/onboarding", fxConsent, null,
                "{\"corridor\":\"AED_TO_USD\",\"beneficiaryName\":\"Ali Noor\",\"beneficiaryAccount\":\"US64SVBKUS6S3300958879\",\"kycTier\":\"ENHANCED\"}",
                201);
        String onboardId = onboarded.path("onboardingId").asText();

        long startNs = System.nanoTime();
        for (int i = 0; i < 25; i++) {
            JsonNode fxQuote = harness.postTpp(tppFx, "/open-banking/v3.1/fx/quotes", fxConsent, "conf-fxq-" + i,
                    "{\"corridor\":\"AED_TO_USD\",\"sourceCurrency\":\"AED\",\"targetCurrency\":\"USD\",\"sourceAmount\":1000.00}",
                    201);
            harness.postTpp(tppFx, "/open-banking/v3.1/fx/remittances", fxConsent, "conf-fxr-" + i,
                    "{\"onboardingId\":\"%s\",\"quoteId\":\"%s\",\"purposeCode\":\"FAMILY_MAINTENANCE\"}"
                            .formatted(onboardId, fxQuote.path("quoteId").asText()),
                    201);
        }
        long burstMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
        assertThat(burstMs).isLessThanOrEqualTo(2500L);

        // 6. OpenAPI 3.1 contract parity check including /portal/sandbox/conformance
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec).contains("/portal/sandbox/conformance:");
    }
}
