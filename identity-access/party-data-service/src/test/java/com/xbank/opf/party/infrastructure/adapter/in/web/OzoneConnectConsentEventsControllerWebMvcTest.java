package com.xbank.opf.party.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xbank.opf.party.application.service.OzoneConnectConsentEventsService;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentEventsAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * OPF-71: WebMvc security, contract, and OpenAPI 3.1 parity tests for Ozone Connect consent actions & events.
 */
@Tags({@Tag("mvp3"), @Tag("OPF-71")})
@WebMvcTest(controllers = {OzoneConnectConsentEventsController.class})
@Import({
        ApiSecurityConfig.class,
        InMemoryConsentRepository.class,
        InMemoryConsentEventsAdapter.class,
        OzoneConnectConsentEventsControllerWebMvcTest.ConsentEventsTestConfig.class
})
class OzoneConnectConsentEventsControllerWebMvcTest {

    @TestConfiguration
    static class ConsentEventsTestConfig {
        @Bean
        OzoneConnectConsentEventsService ozoneConnectConsentEventsService(
                InMemoryConsentRepository consentRepository,
                InMemoryConsentEventsAdapter eventsAdapter
        ) {
            return new OzoneConnectConsentEventsService(consentRepository, eventsAdapter, 50, true);
        }
    }

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-71-api-hub-cert".getBytes(StandardCharsets.UTF_8));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void stubTokens() {
        given(jwtDecoder.decode("hub-events-token")).willReturn(Jwt.withTokenValue("hub-events-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "nebras-api-hub-01")
                .claim("aud", List.of("opf-internal-api"))
                .claim("opf_identity_type", "LFI")
                .claim("scope", "internal:consent.events")
                .claim("client_id", "nebras-api-hub")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        given(jwtDecoder.decode("tpp-forbidden-token")).willReturn(Jwt.withTokenValue("tpp-forbidden-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "tpp-caller-71")
                .claim("aud", List.of("opf-internal-api"))
                .claim("opf_identity_type", "TPP")
                .claim("scope", "internal:consent.events")
                .claim("client_id", "tpp-caller-71")
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());
    }

    @Test
    void executesValidateAugmentPostPatchOutboxEnforcesSecurityAndVerifiesOpenApi31Parity() throws Exception {
        // 1. Auth boundaries: 401 unauthenticated, 403 TPP
        mockMvc.perform(get("/consent/events/outbox")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/consent/events/outbox")
                        .header("Authorization", "Bearer tpp-forbidden-token"))
                .andExpect(status().isForbidden());

        // 2. POST /consent/action/validate (supported -> 200; unsupported -> 422 with clear reason)
        mockMvc.perform(post("/consent/action/validate")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "consentId": "c-web-71",
                                  "tppClientId": "tpp-01",
                                  "consentType": "ACCOUNT_ACCESS",
                                  "permissions": ["ReadAccountsBasic", "ReadBalances"],
                                  "currency": "AED"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(true))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        mockMvc.perform(post("/consent/action/validate")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "consentId": "c-web-71-bad",
                                  "tppClientId": "tpp-01",
                                  "consentType": "UNSUPPORTED_TYPE",
                                  "permissions": ["ReadAccountsBasic"]
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.accepted").value(false))
                .andExpect(jsonPath("$.reasonCode").value("UNSUPPORTED_CONSENT_TYPE"));

        // 3. POST /consent/action/augment -> 200
        mockMvc.perform(post("/consent/action/augment")
                        .header("Authorization", "Bearer hub-events-token")
                        .header("Idempotency-Key", "idem-web-aug-71")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "consentId": "c-web-71",
                                  "tppClientId": "tpp-01",
                                  "customerId": "cust-web-71",
                                  "consentType": "ACCOUNT_ACCESS",
                                  "permissions": ["ReadAccountsBasic"],
                                  "accountIds": ["acc-web-71"],
                                  "lfiMetadata": {"segment": "SME"}
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value("c-web-71"));

        // 4. POST /consent/event (CREATED + duplicate replay)
        String createEventBody = """
                {
                  "eventId": "evt-web-create-71",
                  "consentId": "c-web-71",
                  "tppClientId": "tpp-01",
                  "consentType": "ACCOUNT_ACCESS",
                  "eventType": "CREATED",
                  "permissions": ["ReadAccountsBasic"]
                }
                """;
        mockMvc.perform(post("/consent/event")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createEventBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CREATED"))
                .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post("/consent/event")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createEventBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        // 5. PATCH /consent/event/{consentId} (AUTHORISED)
        mockMvc.perform(patch("/consent/event/c-web-71")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "evt-web-auth-71",
                                  "eventType": "AUTHORISED"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AUTHORISED"));

        // 6. GET /consent/event/{consentId} & GET /consent/events/outbox
        mockMvc.perform(get("/consent/event/c-web-71")
                        .header("Authorization", "Bearer hub-events-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AUTHORISED"));

        mockMvc.perform(get("/consent/events/outbox").param("limit", "10")
                        .header("Authorization", "Bearer hub-events-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));

        // 7. Error mappings: 400 blank body, 404 unknown consent, 409 conflicting duplicate event
        mockMvc.perform(post("/consent/event")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONSENT_EVENT_REQUEST"));

        mockMvc.perform(get("/consent/event/c-does-not-exist")
                        .header("Authorization", "Bearer hub-events-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONSENT_EVENT_NOT_FOUND"));

        mockMvc.perform(post("/consent/event")
                        .header("Authorization", "Bearer hub-events-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": "evt-web-create-71",
                                  "consentId": "c-web-71",
                                  "tppClientId": "tpp-01",
                                  "consentType": "ACCOUNT_ACCESS",
                                  "eventType": "REVOKED",
                                  "permissions": ["ReadAccountsBasic"]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_EVENT_DUPLICATE_CONFLICT"));

        // 8. OpenAPI 3.1 contract parity
        Path openApi = Path.of("../../docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        if (!Files.exists(openApi)) {
            openApi = Path.of("docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml");
        }
        String spec = Files.readString(openApi);
        Set<String> mapped = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream())
                .collect(Collectors.toSet());
        for (String p : List.of(
                "/consent/action/validate",
                "/consent/action/augment",
                "/consent/event",
                "/consent/event/{consentId}",
                "/consent/events/outbox")) {
            assertThat(spec).contains(p + ":");
            assertThat(mapped).contains(p);
        }
    }
}
