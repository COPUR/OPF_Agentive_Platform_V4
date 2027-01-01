package com.xbank.opf.party.infrastructure.conformance;

import com.xbank.opf.party.domain.model.TppLocalO3PrepareCommand;
import com.xbank.opf.party.domain.port.out.TppLocalO3CryptoPort;
import com.xbank.opf.party.infrastructure.adapter.out.security.JcaTppLocalO3CryptoAdapter;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reusable Al Tareq conformance and buddy-testing driver enforcing FAPI 2.0 interaction IDs,
 * RFC 8705 mTLS thumbprints, JWT claim separation, consent lifecycle, and OpenAPI parity.
 */
final class AlTareqConformanceHarness {

    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final MockMvc mockMvc;
    private final JwtDecoder jwtDecoder;
    private final String thumbprint;
    private final JcaTppLocalO3CryptoAdapter localO3Crypto = new JcaTppLocalO3CryptoAdapter();

    AlTareqConformanceHarness(MockMvc mockMvc, JwtDecoder jwtDecoder, String certSeed) {
        this.mockMvc = mockMvc;
        this.jwtDecoder = jwtDecoder;
        this.thumbprint = MtlsCertificateBindingValidator.computeX5tS256(
                certSeed.getBytes(StandardCharsets.UTF_8));
    }

    TppLocalO3CryptoPort.PreparedCryptoBundle prepareLocalO3ParAndClientAssertion(
            String specRelease,
            String clientId,
            String consentId,
            String creditorIban,
            String userName,
            String tradingName
    ) {
        return localO3Crypto.prepareAllLocalArtifacts(
                new TppLocalO3PrepareCommand(
                        "conf-o3-" + consentId,
                        specRelease,
                        clientId,
                        ISSUER,
                        "conf-tpp-sig-kid",
                        "conf-lfi-enc-kid",
                        "https://tpp.sandbox.example.test/callback",
                        "openid accounts payments",
                        "code",
                        consentId,
                        creditorIban,
                        userName,
                        tradingName,
                        tradingName,
                        "EcommerceGoods",
                        "al_tareq_conformance_pkce_verifier_0123456789_abcdef",
                        "state-" + consentId,
                        "nonce-" + consentId,
                        300,
                        false,
                        null,
                        "TPP",
                        "conf-o3-" + UUID.randomUUID()
                ),
                Instant.now()
        );
    }

    String thumbprint() {
        return thumbprint;
    }

    String issueJwt(String tokenValue, String subject, String identityType, String audience, String scope) {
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

    String createAndAuthoriseConsent(String operatorToken, String customerToken, String scope) throws Exception {
        MvcResult createRes = mockMvc.perform(post("/internal/sca/consent")
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"%s\",\"ttlMinutes\":15}".formatted(scope)))
                .andExpect(status().isCreated())
                .andReturn();
        String consentId = JSON.readTree(createRes.getResponse().getContentAsString()).path("consentId").asText();

        mockMvc.perform(post("/internal/sca/consent/{consentId}/authorize", consentId)
                        .header("Authorization", "Bearer " + customerToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());
        return consentId;
    }

    void revokeConsent(String operatorToken, String consentId) throws Exception {
        mockMvc.perform(delete("/internal/sca/consent/{consentId}", consentId)
                        .header("Authorization", "Bearer " + operatorToken)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint))
                .andExpect(status().isOk());
    }

    JsonNode postTpp(String token, String path, String consentId, String idempotencyKey, String body, int expectedStatus)
            throws Exception {
        String interactionId = "conf-" + UUID.randomUUID();
        var builder = post(path)
                .header("Authorization", "Bearer " + token)
                .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                .header("X-Consent-ID", consentId)
                .header("X-FAPI-Interaction-ID", interactionId)
                .contentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        if (body != null) {
            builder.content(body);
        }
        var action = mockMvc.perform(builder).andExpect(status().is(expectedStatus));
        if (expectedStatus < 400) {
            action.andExpect(header().string("X-FAPI-Interaction-ID", interactionId));
        }
        return JSON.readTree(action.andReturn().getResponse().getContentAsString());
    }

    JsonNode getTpp(String token, String path, String consentId, int expectedStatus) throws Exception {
        String interactionId = "conf-" + UUID.randomUUID();
        var action = mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + token)
                        .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, thumbprint)
                        .header("X-Consent-ID", consentId)
                        .header("X-FAPI-Interaction-ID", interactionId))
                .andExpect(status().is(expectedStatus));
        if (expectedStatus < 400) {
            action.andExpect(header().string("X-FAPI-Interaction-ID", interactionId));
        }
        return JSON.readTree(action.andReturn().getResponse().getContentAsString());
    }
}
