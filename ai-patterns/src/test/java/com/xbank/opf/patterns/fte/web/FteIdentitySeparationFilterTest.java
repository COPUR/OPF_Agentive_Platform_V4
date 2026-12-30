package com.xbank.opf.patterns.fte.web;

import tools.jackson.databind.ObjectMapper;
import com.xbank.opf.patterns.fte.AgentFteController;
import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.identity.domain.FteIdentityFamily;
import com.xbank.opf.patterns.fte.scrum.workflow.ScrumCeremoniesWorkflow;
import io.temporal.client.WorkflowClient;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FteIdentitySeparationFilterTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    private final FteIdentitySeparationFilter filter = new FteIdentitySeparationFilter(
            new ObjectMapper(),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    private MockMvc buildMockMvc() {
        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(null, null, null, null, null) {
            @Override
            public String dispatchTask(AgentFteRole role, String taskPrompt) {
                return "OK:" + role.name();
            }
        };
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        ScrumCeremoniesWorkflow stub = mock(ScrumCeremoniesWorkflow.class);
        when(workflowClient.newWorkflowStub(ScrumCeremoniesWorkflow.class, "wf-123")).thenReturn(stub);

        return MockMvcBuilders
                .standaloneSetup(new AgentFteController(coordinator), new FteScrumController(workflowClient))
                .addFilters(filter)
                .build();
    }

    @Test
    void enforcesAgentExecutionAndHitlSeparationOfDuties() throws Exception {
        MockMvc mockMvc = buildMockMvc();

        // Missing auth -> 401
        mockMvc.perform(post("/api/fte/compliance_validation/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prompt\":\"Audit\"}"))
                .andExpect(status().isUnauthorized());

        // AGENT_FTE and INTERNAL_OPERATOR can invoke /api/fte/{role}/execute -> 200
        for (FteIdentityFamily allowed : new FteIdentityFamily[]{FteIdentityFamily.AGENT_FTE, FteIdentityFamily.INTERNAL_OPERATOR}) {
            MvcResult res = mockMvc.perform(post("/api/fte/compliance_validation/execute")
                            .header("Authorization", "Bearer " + jwt(allowed.name(), "opf-internal-api", NOW.plusSeconds(300)))
                            .header(FteIdentitySeparationFilter.IDENTITY_TYPE_HEADER, allowed.name())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"prompt\":\"Audit\"}"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertEquals(allowed, res.getRequest().getAttribute(FteIdentitySeparationFilter.VERIFIED_IDENTITY_ATTRIBUTE));
        }

        // TPP, CUSTOMER, LFI forbidden from /api/fte/{role}/execute -> 403
        for (String forbidden : new String[]{"TPP", "CUSTOMER", "LFI"}) {
            mockMvc.perform(post("/api/fte/compliance_validation/execute")
                            .header("Authorization", "Bearer " + jwt(forbidden, "opf-internal-api", NOW.plusSeconds(300)))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"prompt\":\"Audit\"}"))
                    .andExpect(status().isForbidden());
        }

        // HITL approval gate: AGENT_FTE MUST NOT self-approve -> 403!
        mockMvc.perform(post("/api/fte/scrum/wf-123/approve?approved=true")
                        .header("Authorization", "Bearer " + jwt("AGENT_FTE", "opf-internal-api", NOW.plusSeconds(300))))
                .andExpect(status().isForbidden());

        // HITL approval gate: INTERNAL_OPERATOR is allowed -> 200!
        mockMvc.perform(post("/api/fte/scrum/wf-123/approve?approved=true")
                        .header("Authorization", "Bearer " + jwt("INTERNAL_OPERATOR", "opf-internal-api", NOW.plusSeconds(300))))
                .andExpect(status().isOk());
    }

    @Test
    void blocksSpoofingAudienceMismatchExpiredTokensAndProtectsWebsocketPath() throws Exception {
        MockMvc mockMvc = buildMockMvc();

        // Spoofed INTERNAL_OPERATOR header on AGENT_FTE JWT -> 403
        mockMvc.perform(post("/api/fte/scrum/wf-123/approve?approved=true")
                        .header("Authorization", "Bearer " + jwt("AGENT_FTE", "opf-internal-api", NOW.plusSeconds(300)))
                        .header(FteIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "INTERNAL_OPERATOR"))
                .andExpect(status().isForbidden());

        // Audience mismatch -> 403
        mockMvc.perform(post("/api/fte/compliance_validation/execute")
                        .header("Authorization", "Bearer " + jwt("AGENT_FTE", "opf-developer-api", NOW.plusSeconds(300)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prompt\":\"Audit\"}"))
                .andExpect(status().isForbidden());

        // Expired token -> 401
        mockMvc.perform(post("/api/fte/compliance_validation/execute")
                        .header("Authorization", "Bearer " + jwt("AGENT_FTE", "opf-internal-api", NOW.minusSeconds(1)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prompt\":\"Audit\"}"))
                .andExpect(status().isUnauthorized());

        // Unknown header value -> 403
        mockMvc.perform(post("/api/fte/compliance_validation/execute")
                        .header(FteIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "INVALID"))
                .andExpect(status().isForbidden());

        // WebSocket path rejects TPP with 403
        mockMvc.perform(get("/ws/agent-fte")
                        .header(FteIdentitySeparationFilter.IDENTITY_TYPE_HEADER, "TPP"))
                .andExpect(status().isForbidden());

        // Non-FTE route bypasses filter
        mockMvc.perform(get("/actuator/health")).andExpect(status().isNotFound());

        // /api/fte/scrum/start rejects unauthenticated (401) and external identities (403) before controller execution
        mockMvc.perform(post("/api/fte/scrum/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sprintContext\":\"OPF-18.5\"}"))
                .andExpect(status().isUnauthorized());
        for (String external : new String[]{"TPP", "CUSTOMER", "LFI"}) {
            mockMvc.perform(post("/api/fte/scrum/start")
                            .header("Authorization", "Bearer " + jwt(external, "opf-internal-api", NOW.plusSeconds(300)))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sprintContext\":\"OPF-18.5\"}"))
                    .andExpect(status().isForbidden());
        }

        io.temporal.testing.TestWorkflowEnvironment env = io.temporal.testing.TestWorkflowEnvironment.newInstance();
        try {
            io.temporal.worker.Worker worker = env.newWorker("FTE_SCRUM_TASK_QUEUE");
            worker.registerWorkflowImplementationTypes(com.xbank.opf.patterns.fte.scrum.workflow.ScrumCeremoniesWorkflowImpl.class);
            env.start();
            MockMvc scrumMvc = MockMvcBuilders
                    .standaloneSetup(new FteScrumController(env.getWorkflowClient()))
                    .addFilters(filter)
                    .build();
            scrumMvc.perform(post("/api/fte/scrum/start")
                            .header("Authorization", "Bearer " + jwt("AGENT_FTE", "opf-internal-api", NOW.plusSeconds(300)))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sprintContext\":\"OPF-18.5\"}"))
                    .andExpect(status().isOk());
        } finally {
            env.close();
        }

        assertEquals(java.util.Optional.of(FteIdentityFamily.AGENT_FTE), FteIdentityFamily.parse("agent_fte"));
        assertTrue(FteIdentityFamily.parse(null).isEmpty());
    }

    private static String jwt(String identityType, String audience, Instant exp) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String body = String.format(
                "{\"sub\":\"fte-1\",\"opf_identity_type\":\"%s\",\"aud\":[\"%s\"],\"exp\":%d}",
                identityType, audience, exp.getEpochSecond()
        );
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(body.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }
}
