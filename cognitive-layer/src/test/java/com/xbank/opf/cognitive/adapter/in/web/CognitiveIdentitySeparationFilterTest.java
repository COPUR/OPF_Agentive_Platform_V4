package com.xbank.opf.cognitive.adapter.in.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xbank.opf.cognitive.domain.model.CallerIdentity;
import com.xbank.opf.cognitive.domain.model.IdentityFamily;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CognitiveIdentitySeparationFilterTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    private final CognitiveIdentitySeparationFilter filter = new CognitiveIdentitySeparationFilter(
            new ObjectMapper(),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(
                    new OpenFinanceController(authHeader -> "ACCOUNTS_OK"),
                    new DeveloperPortalController()
            )
            .addFilters(filter)
            .build();

    @Test
    void enforcesIdentitySeparationOnOpenFinanceAccountsEndpoint() throws Exception {
        // Missing auth -> 401
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts"))
                .andExpect(status().isUnauthorized());

        // TPP with matching audience -> 200
        MvcResult tppOk = mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "Bearer " + jwt("tpp-01", "TPP", "opf-open-finance-api", NOW.plusSeconds(300))))
                .andExpect(status().isOk())
                .andReturn();
        CallerIdentity caller = (CallerIdentity) tppOk.getRequest()
                .getAttribute(CognitiveIdentitySeparationFilter.CALLER_IDENTITY_ATTRIBUTE);
        assertEquals(IdentityFamily.TPP, caller.family());
        assertEquals("tpp-01", caller.principal());

        // CUSTOMER with DPoP token -> 200
        mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                        .header("Authorization", "DPoP " + jwt("cust-01", "CUSTOMER", "opf-open-finance-api", NOW.plusSeconds(300))))
                .andExpect(status().isOk());

        // INTERNAL_OPERATOR, LFI, AGENT_FTE rejected -> 403
        for (String forbidden : new String[]{"INTERNAL_OPERATOR", "LFI", "AGENT_FTE"}) {
            mockMvc.perform(get("/open-banking/v3.1/aisp/accounts")
                            .header("Authorization", "Bearer " + jwt("u1", forbidden, "opf-open-finance-api", NOW.plusSeconds(300))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void enforcesIdentitySeparationOnDeveloperPortalAndBlocksSpoofingAndExpiredTokens() throws Exception {
        // TPP allowed on /souq/tpps/apply -> 200
        mockMvc.perform(post("/souq/tpps/apply")
                        .header("Authorization", "Bearer " + jwt("tpp-applicant", "TPP", "opf-developer-api", NOW.plusSeconds(300)))
                        .header(CognitiveIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "TPP")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isOk());

        // CUSTOMER rejected on /souq/tpps/apply -> 403
        mockMvc.perform(post("/souq/tpps/apply")
                        .header("Authorization", "Bearer " + jwt("cust-01", "CUSTOMER", "opf-developer-api", NOW.plusSeconds(300)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isForbidden());

        // Spoofed gateway header (TPP header vs AGENT_FTE JWT) -> 403
        mockMvc.perform(post("/souq/tpps/apply")
                        .header("Authorization", "Bearer " + jwt("agent-1", "AGENT_FTE", "opf-developer-api", NOW.plusSeconds(300)))
                        .header(CognitiveIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "TPP")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isForbidden());

        // Audience mismatch -> 403
        mockMvc.perform(post("/souq/tpps/apply")
                        .header("Authorization", "Bearer " + jwt("tpp-01", "TPP", "opf-internal-api", NOW.plusSeconds(300)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isForbidden());

        // Expired JWT -> 401
        mockMvc.perform(post("/souq/tpps/apply")
                        .header("Authorization", "Bearer " + jwt("tpp-01", "TPP", "opf-developer-api", NOW.minusSeconds(10)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isUnauthorized());

        // Unknown header identity -> 403
        mockMvc.perform(post("/souq/tpps/apply")
                        .header(CognitiveIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "UNKNOWN_TYPE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isForbidden());

        // Missing identity claim in JWT -> 403
        String headerB64 = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String payloadB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"no-type\",\"exp\":" + NOW.plusSeconds(300).getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(post("/souq/tpps/apply")
                        .header("Authorization", "Bearer " + headerB64 + "." + payloadB64 + ".sig")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nebras Pay\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void enforcesAiIntentBoundaryAndDomainModelValidation() throws Exception {
        // AI intent route rejects TPP with 403, permits AGENT_FTE (reaches 404 since no controller mapped in standalone)
        mockMvc.perform(post("/ai-intent/execute")
                        .header(CognitiveIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "TPP"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/ai-intent/execute")
                        .header(CognitiveIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "AGENT_FTE"))
                .andExpect(status().isNotFound());

        // Health endpoint bypasses filter
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isNotFound());

        assertEquals(java.util.Optional.of(IdentityFamily.AGENT_FTE), IdentityFamily.parse("agent-fte"));
        assertTrue(IdentityFamily.parse(" ").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new CallerIdentity(" ", IdentityFamily.TPP, "aud"));
    }

    private static String jwt(String sub, String identityType, String audience, Instant exp) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"ES256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String body = String.format(
                "{\"sub\":\"%s\",\"opf_identity_type\":\"%s\",\"aud\":[\"%s\"],\"exp\":%d}",
                sub, identityType, audience, exp.getEpochSecond()
        );
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(body.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }
}
