package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.BulkPayrollService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.domain.model.BulkFileFormat;
import com.xbank.opf.party.domain.model.BulkPaymentItem;
import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.infrastructure.adapter.in.web.BulkPayrollController;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryBulkBatchRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConfirmationOfPayeeAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OPF-33 (OF-J3): Executable end-to-end journey test for Corporate Payroll & Supplier Batch
 * (OF-11, OF-14, OF-19): bulk file preparation with SHA-256 file hash audit, Confirmation of Payee,
 * dual distinct operator approval, idempotent execution, item reconciliation, and instant revocation.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-J3")})
@WebMvcTest(controllers = {
        ConsentController.class,
        BulkPayrollController.class
})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryBulkBatchRepositoryAdapter.class,
        InMemoryConfirmationOfPayeeAdapter.class,
        OfJ3PayrollBatchJourneyTest.BulkJourneyServicesConfig.class
})
class OfJ3PayrollBatchJourneyTest {

    @TestConfiguration
    static class BulkJourneyServicesConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        BulkPayrollService bulkPayrollService(
                ConsentManagementService consentService,
                InMemoryBulkBatchRepositoryAdapter batchRepo,
                InMemoryConfirmationOfPayeeAdapter copAdapter
        ) {
            return new BulkPayrollService(consentService, batchRepo, copAdapter, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOfJ3PayrollBatchFileHashAuditCopDualApprovalExecuteAndReconcileJourney() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-j3-gateway-cert".getBytes(StandardCharsets.UTF_8));

        String operatorOneToken = registerJwt("tok-j3-op-1", "ops-maker-1", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String operatorTwoToken = registerJwt("tok-j3-op-2", "ops-checker-2", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-j3-cust", "cust-corp-1", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppPispToken = registerJwt("tok-j3-tpp-pisp", "tpp-corp-1", "TPP", "opf-open-finance-api",
                "openfinance:payments", thumbprint);
        String tppAispOnlyToken = registerJwt("tok-j3-tpp-aisp", "tpp-aisp-1", "TPP", "opf-open-finance-api",
                "openfinance:accounts.read", thumbprint);

        // 1. Auth & scope fail-closed guards
        mockMvc.perform(get("/open-banking/v3.1/bulk/batches").header("X-Consent-ID", "c-none"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppAispOnlyToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", "c-none"))
                .andExpect(status().isForbidden());

        // 2. Create & authorise payments consent
        MvcResult createConsent = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorOneToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"payments\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(createConsent.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        // 3. Guardrail: null fileFormat / missing declaredFileHash fail cleanly with 400 (not 500 NPE)
        mockMvc.perform(post("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j3-null-fields")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchReference": "PAYROLL-NULL-1",
                                  "items": [
                                    {"itemId":"EMP-1","creditorName":"Amina Al Mansoori","creditorIban":"AE070331234567890123456","amount":12000.00,"currency":"AED"}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BULK_REQUEST"));

        // 3b. Guardrail: tampered file hash fails closed (422 BULK_FILE_HASH_MISMATCH)
        mockMvc.perform(post("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j3-tamper-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchReference": "PAYROLL-DEC-2026",
                                  "fileFormat": "PAIN_001",
                                  "declaredFileHash": "0000000000000000000000000000000000000000000000000000000000000000",
                                  "items": [
                                    {"itemId":"EMP-1","creditorName":"Amina Al Mansoori","creditorIban":"AE070331234567890123456","amount":12000.00,"currency":"AED"}
                                  ]
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BULK_FILE_HASH_MISMATCH"));

        // 4. CoP NO_MATCH item blocks batch execution (OF-14)
        List<BulkPaymentItem> badCopItems = List.of(
                BulkPaymentItem.of("SUP-BAD", "Mismatch Vendor", "AE990000000000000000001", new BigDecimal("500.00"), "AED")
        );
        String badCopHash = BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.CSV, "SUPPLIER-BAD-1", badCopItems);

        MvcResult badBatchRes = mockMvc.perform(post("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j3-badcop-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchReference": "SUPPLIER-BAD-1",
                                  "fileFormat": "CSV",
                                  "declaredFileHash": "%s",
                                  "items": [
                                    {"itemId":"SUP-BAD","creditorName":"Mismatch Vendor","creditorIban":"AE990000000000000000001","amount":500.00,"currency":"AED"}
                                  ]
                                }
                                """.formatted(badCopHash)))
                .andExpect(status().isCreated())
                .andReturn();
        String badBatchId = JSON.readTree(badBatchRes.getResponse().getContentAsString()).path("batchId").asText();

        mockMvc.perform(post("/open-banking/v3.1/bulk/batches/{batchId}/cop-check", badBatchId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"))
                .andExpect(jsonPath("$.items[0].copResult").value("NO_MATCH"));

        // 5. Prepare valid corporate payroll batch with matching SHA-256 hash & idempotent replay
        List<BulkPaymentItem> payrollItems = List.of(
                BulkPaymentItem.of("EMP-1", "Amina Al Mansoori", "AE070331234567890123456", new BigDecimal("12000.00"), "AED"),
                BulkPaymentItem.of("SUP-2", "DEWA Utility PJSC", "AE490339876543210987654", new BigDecimal("3500.00"), "AED")
        );
        String validHash = BulkPayrollBatch.computeCanonicalFileHash(BulkFileFormat.PAIN_001, "PAYROLL-DEC-2026", payrollItems);

        String validBody = """
                {
                  "batchReference": "PAYROLL-DEC-2026",
                  "fileFormat": "PAIN_001",
                  "declaredFileHash": "%s",
                  "items": [
                    {"itemId":"EMP-1","creditorName":"Amina Al Mansoori","creditorIban":"AE070331234567890123456","amount":12000.00,"currency":"AED"},
                    {"itemId":"SUP-2","creditorName":"DEWA Utility PJSC","creditorIban":"AE490339876543210987654","amount":3500.00,"currency":"AED"}
                  ]
                }
                """.formatted(validHash);

        MvcResult batchRes = mockMvc.perform(post("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j3-payroll-001")
                        .header("X-FAPI-Interaction-ID", "fapi-j3-prep-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j3-prep-1"))
                .andExpect(jsonPath("$.auditedFileHash").value(validHash))
                .andExpect(jsonPath("$.status").value("PREPARED"))
                .andReturn();
        String batchId = JSON.readTree(batchRes.getResponse().getContentAsString()).path("batchId").asText();

        // Idempotent replay returns exact batchId
        mockMvc.perform(post("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j3-payroll-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.batchId").value(batchId));

        // 6. Run CoP verification (OF-14)
        mockMvc.perform(post("/open-banking/v3.1/bulk/batches/{batchId}/cop-check", batchId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COP_VERIFIED"));

        // 7. Dual approval guardrail: execute fails before 2 distinct internal operator approvals
        mockMvc.perform(post("/open-banking/v3.1/bulk/batches/{batchId}/execute", batchId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BULK_STATE_CONFLICT"));

        mockMvc.perform(post("/internal/sca/bulk/batches/{batchId}/approvals", batchId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/internal/sca/bulk/batches/{batchId}/approvals", batchId)
                        .header("Authorization", "Bearer " + operatorOneToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approverIds.length()").value(1));

        // Same operator twice rejected
        mockMvc.perform(post("/internal/sca/bulk/batches/{batchId}/approvals", batchId)
                        .header("Authorization", "Bearer " + operatorOneToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BULK_STATE_CONFLICT"));

        // Second distinct operator completes dual approval
        mockMvc.perform(post("/internal/sca/bulk/batches/{batchId}/approvals", batchId)
                        .header("Authorization", "Bearer " + operatorTwoToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approverIds.length()").value(2));

        // 8. Execute bulk batch (OF-11) + reconcile item status (OF-19)
        mockMvc.perform(post("/open-banking/v3.1/bulk/batches/{batchId}/execute", batchId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", "fapi-j3-exec-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-j3-exec-1"))
                .andExpect(jsonPath("$.status").value("EXECUTED"))
                .andExpect(jsonPath("$.totalAmount").value(15500.00));

        mockMvc.perform(get("/open-banking/v3.1/bulk/batches/{batchId}/reconciliation", batchId)
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchId))
                .andExpect(jsonPath("$.auditedFileHash").value(validHash))
                .andExpect(jsonPath("$.items[0].reconciliationStatus").value("SETTLED"))
                .andExpect(jsonPath("$.items[1].reconciliationStatus").value("SETTLED"));

        // List bounded batches happy path (200)
        mockMvc.perform(get("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));

        // 9. Instant revocation blocks subsequent bulk operations
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorOneToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        mockMvc.perform(get("/open-banking/v3.1/bulk/batches")
                        .header("Authorization", "Bearer " + tppPispToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 10. OpenAPI 3.1 contract parity check for OF-J3 routes
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        assertThat(spec)
                .contains("/open-banking/v3.1/bulk/batches:")
                .contains("/open-banking/v3.1/bulk/batches/{batchId}/cop-check:")
                .contains("/open-banking/v3.1/bulk/batches/{batchId}/execute:")
                .contains("/open-banking/v3.1/bulk/batches/{batchId}/reconciliation:")
                .contains("/internal/sca/bulk/batches/{batchId}/approvals:");
    }

    private String registerJwt(
            String tokenValue,
            String subject,
            String identityType,
            String audience,
            String scope,
            String thumbprint
    ) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue(tokenValue)
                .header("alg", "RS256")
                .issuer(ISSUER)
                .subject(subject)
                .audience(List.of(audience))
                .issuedAt(now.minusSeconds(10))
                .expiresAt(now.plusSeconds(300))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("client_id", "al-tareq-client-1")
                .claim("cnf", Map.of("x5t#S256", thumbprint))
                .build();
        given(jwtDecoder.decode(tokenValue)).willReturn(jwt);
        return tokenValue;
    }
}
