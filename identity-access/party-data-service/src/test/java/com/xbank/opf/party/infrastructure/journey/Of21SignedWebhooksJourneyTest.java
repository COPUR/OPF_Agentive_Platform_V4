package com.xbank.opf.party.infrastructure.journey;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.WebhookNotificationService;
import com.xbank.opf.party.infrastructure.adapter.in.web.ConsentController;
import com.xbank.opf.party.infrastructure.adapter.in.web.WebhookNotificationController;
import com.xbank.opf.party.infrastructure.adapter.out.messaging.DryRunWebhookTransportAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryWebhookRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.security.HmacWebhookSignerAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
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
import tools.jackson.databind.JsonNode;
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
 * OPF-29 (OF-21): Executable E2E journey test for Signed Webhooks & Event Notifications to TPPs
 * with exponential retry / DLQ, CloudEvents headers (ceId, ceType, traceparent, mandateId),
 * HMAC-SHA256 signatures, AsyncAPI 3.0 + OpenAPI 3.1 parity, and instant consent revocation.
 */
@Tags({@Tag("mvp"), @Tag("mvp2"), @Tag("mvp3"), @Tag("OF-21")})
@WebMvcTest(controllers = {
        ConsentController.class,
        WebhookNotificationController.class
})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryWebhookRepositoryAdapter.class,
        HmacWebhookSignerAdapter.class,
        DryRunWebhookTransportAdapter.class,
        Of21SignedWebhooksJourneyTest.WebhookJourneyConfig.class
})
class Of21SignedWebhooksJourneyTest {

    @TestConfiguration
    static class WebhookJourneyConfig {
        @Bean
        ConsentManagementService consentManagementService(InMemoryConsentRepository repository) {
            return new ConsentManagementService(repository, 15);
        }

        @Bean
        WebhookNotificationService webhookNotificationService(
                ConsentManagementService consentService,
                InMemoryWebhookRepositoryAdapter repo,
                HmacWebhookSignerAdapter signer,
                DryRunWebhookTransportAdapter transport
        ) {
            return new WebhookNotificationService(consentService, repo, signer, transport, 50, 3, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void executesFullOf21SignedWebhookSubscriptionDeliveryRetryDlqAndRevocationJourney() throws Exception {
        String thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                "opf-21-gateway-cert".getBytes(StandardCharsets.UTF_8));

        String operatorToken = registerJwt("tok-21-op", "ops-wh-1", "INTERNAL_OPERATOR", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String customerToken = registerJwt("tok-21-cust", "cust-wh-1", "CUSTOMER", "opf-internal-api",
                "internal:consent.manage", thumbprint);
        String tppWebhookToken = registerJwt("tok-21-tpp-wh", "tpp-wh-1", "TPP", "opf-open-finance-api",
                "openfinance:webhooks", thumbprint);
        String tppFxOnlyToken = registerJwt("tok-21-tpp-fx", "tpp-fx-1", "TPP", "opf-open-finance-api",
                "openfinance:fx", thumbprint);

        // 1. Auth & scope fail-closed guards
        mockMvc.perform(get("/open-banking/v3.1/webhooks/subscriptions").header("X-Consent-ID", "c-none"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/open-banking/v3.1/webhooks/subscriptions")
                        .header("Authorization", "Bearer " + tppFxOnlyToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", "c-none"))
                .andExpect(status().isForbidden());

        // 2. Create & authorise webhooks consent
        MvcResult createConsent = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"webhooks\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(createConsent.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        // 3. Reject insecure http:// callbackUrl (400 INVALID_WEBHOOK_REQUEST)
        mockMvc.perform(post("/open-banking/v3.1/webhooks/subscriptions")
                        .header("Authorization", "Bearer " + tppWebhookToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j21-bad-url")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "callbackUrl": "http://insecure.example.test/hook",
                                  "eventTypes": ["ae.opf.insurance.policy.issued.v1"],
                                  "signingKeyAlias": "tpp-hmac-v1"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_REQUEST"));

        // 4. Register healthy HTTPS subscription & idempotent replay
        String subBody = """
                {
                  "callbackUrl": "https://webhooks.tpp.xbank.test/opf-events",
                  "eventTypes": ["ae.opf.consent.revoked.v1", "ae.opf.insurance.policy.issued.v1"],
                  "signingKeyAlias": "tpp-hmac-v1"
                }
                """;
        MvcResult subRes = mockMvc.perform(post("/open-banking/v3.1/webhooks/subscriptions")
                        .header("Authorization", "Bearer " + tppWebhookToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j21-sub-ok")
                        .header("X-FAPI-Interaction-ID", "fapi-21-sub-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(subBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-FAPI-Interaction-ID", "fapi-21-sub-1"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        String okSubId = JSON.readTree(subRes.getResponse().getContentAsString()).path("subscriptionId").asText();

        mockMvc.perform(post("/open-banking/v3.1/webhooks/subscriptions")
                        .header("Authorization", "Bearer " + tppWebhookToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j21-sub-ok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(subBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subscriptionId").value(okSubId));

        // 5. Dispatch signed event notification with CloudEvents headers (ceType, traceparent, mandateId)
        mockMvc.perform(post("/internal/sca/webhooks/dispatch")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subscriptionId": "%s",
                                  "ceId": "ce-wh-ok-1",
                                  "ceType": "ae.opf.insurance.policy.issued.v1",
                                  "mandateId": "%s",
                                  "payloadJson": "{\\"policyNumber\\":\\"POL-UAE-1\\"}"
                                }
                                """.formatted(okSubId, consentId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.attemptCount").value(1))
                .andExpect(jsonPath("$.hmacSignature").isNotEmpty())
                .andExpect(jsonPath("$.traceparent").value("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"));

        // 6. Register unreachable callback -> RETRY_SCHEDULED (1) -> retry (2) -> DEAD_LETTER (3)
        MvcResult failSubRes = mockMvc.perform(post("/open-banking/v3.1/webhooks/subscriptions")
                        .header("Authorization", "Bearer " + tppWebhookToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("Idempotency-Key", "j21-sub-fail")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "callbackUrl": "https://callback.tpp.unreachable.invalid/opf-events",
                                  "eventTypes": ["ae.opf.consent.revoked.v1"],
                                  "signingKeyAlias": "tpp-hmac-v1"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String failSubId = JSON.readTree(failSubRes.getResponse().getContentAsString()).path("subscriptionId").asText();

        MvcResult dlqStart = mockMvc.perform(post("/internal/sca/webhooks/dispatch")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subscriptionId": "%s",
                                  "ceId": "ce-wh-fail-1",
                                  "ceType": "ae.opf.consent.revoked.v1",
                                  "mandateId": "%s",
                                  "payloadJson": "{\\"reason\\":\\"CustomerRevoked\\"}"
                                }
                                """.formatted(failSubId, consentId)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("RETRY_SCHEDULED"))
                .andExpect(jsonPath("$.attemptCount").value(1))
                .andReturn();
        String deliveryId = JSON.readTree(dlqStart.getResponse().getContentAsString()).path("deliveryId").asText();

        mockMvc.perform(post("/internal/sca/webhooks/deliveries/{deliveryId}/retry", deliveryId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETRY_SCHEDULED"))
                .andExpect(jsonPath("$.attemptCount").value(2));

        mockMvc.perform(post("/internal/sca/webhooks/deliveries/{deliveryId}/retry", deliveryId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEAD_LETTER"))
                .andExpect(jsonPath("$.attemptCount").value(3));

        // 7. Bounded TPP delivery history read
        MvcResult delivList = mockMvc.perform(get("/open-banking/v3.1/webhooks/deliveries")
                        .header("Authorization", "Bearer " + tppWebhookToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andReturn();
        JsonNode listJson = JSON.readTree(delivList.getResponse().getContentAsString());
        assertThat(listJson.path("items").size()).isEqualTo(2);

        // 8. Instant consent revocation blocks subsequent reads
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());

        mockMvc.perform(get("/open-banking/v3.1/webhooks/subscriptions")
                        .header("Authorization", "Bearer " + tppWebhookToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_STATE_CONFLICT"));

        // 9. AsyncAPI 3.0 & OpenAPI 3.1 contract parity checks
        Path asyncApi = Path.of("../../docs/asyncapi/opf-v4-webhook-notifications-asyncapi-3.0.yaml");
        if (!Files.exists(asyncApi)) {
            asyncApi = Path.of("docs/asyncapi/opf-v4-webhook-notifications-asyncapi-3.0.yaml");
        }
        String asyncSpec = Files.readString(asyncApi);
        assertThat(asyncSpec)
                .contains("asyncapi: \"3.0.0\"")
                .contains("opf.webhook.delivery.v1")
                .contains("opf.webhook.dlq.v1")
                .contains("ce_id")
                .contains("ce_type")
                .contains("traceparent")
                .contains("mandateid")
                .contains("X-OPF-Webhook-Signature");

        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String openApiSpec = Files.readString(openApi);
        assertThat(openApiSpec)
                .contains("/open-banking/v3.1/webhooks/subscriptions:")
                .contains("/open-banking/v3.1/webhooks/deliveries:")
                .contains("/internal/sca/webhooks/dispatch:")
                .contains("/internal/sca/webhooks/deliveries/{deliveryId}/retry:");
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
