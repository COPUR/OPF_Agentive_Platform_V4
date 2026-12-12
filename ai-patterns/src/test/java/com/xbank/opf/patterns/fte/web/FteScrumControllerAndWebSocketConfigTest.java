package com.xbank.opf.patterns.fte.web;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.scrum.workflow.ScrumCeremoniesActivities;
import com.xbank.opf.patterns.fte.scrum.workflow.ScrumCeremoniesWorkflowImpl;
import com.xbank.opf.patterns.fte.web.websocket.AgentFteWebSocketHandler;
import com.xbank.opf.patterns.fte.web.websocket.WebSocketConfig;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FteScrumControllerAndWebSocketConfigTest {

    @Test
    void scrumControllerStartsWorkflowAndSendsApprovalSignal() {
        TestWorkflowEnvironment env = TestWorkflowEnvironment.newInstance();
        try {
            Worker worker = env.newWorker("FTE_SCRUM_TASK_QUEUE");
            worker.registerWorkflowImplementationTypes(ScrumCeremoniesWorkflowImpl.class);
            worker.registerActivitiesImplementations(new ScrumCeremoniesActivities() {
                @Override public String runSprintPlanning(String backlog) { return "plan"; }
                @Override public String runDailyStandup(String sprintGoal) { return "standup"; }
                @Override public String runSprintReview(String deliverable) { return "review"; }
                @Override public String runSprintRetrospective(String performanceMetrics) { return "retro"; }
                @Override public String generateScrumReport(String p, String s, String r, String t) { return "report"; }
            });
            env.start();

            FteScrumController controller = new FteScrumController(env.getWorkflowClient());
            ResponseEntity<Map<String, String>> startResp = controller.startScrumCycle(Map.of("sprintContext", "OPF-4"));
            assertEquals(HttpStatus.OK, startResp.getStatusCode());
            assertEquals("STARTED", startResp.getBody().get("status"));
            String workflowId = startResp.getBody().get("workflowId");
            assertTrue(workflowId.startsWith("scrum-workflow-"));

            ResponseEntity<Map<String, String>> approveResp = controller.approveScrumReport(workflowId, true);
            assertEquals(HttpStatus.OK, approveResp.getStatusCode());
            assertEquals("SIGNAL_SENT", approveResp.getBody().get("status"));
            assertEquals("true", approveResp.getBody().get("approved"));
        } finally {
            env.close();
        }
    }

    @Test
    void webSocketConfigRegistersAgentFteEndpointWithWildcardOrigins() {
        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(null, null, null, null, null) {
            @Override
            public String dispatchTask(AgentFteRole role, String taskPrompt) {
                return "ok";
            }
        };
        AgentFteWebSocketHandler handler = new AgentFteWebSocketHandler(coordinator);
        WebSocketConfig config = new WebSocketConfig(handler);

        WebSocketHandlerRegistry registry = mock(WebSocketHandlerRegistry.class);
        WebSocketHandlerRegistration registration = mock(WebSocketHandlerRegistration.class);
        when(registry.addHandler(handler, "/ws/agent-fte")).thenReturn(registration);
        when(registration.setAllowedOrigins("*")).thenReturn(registration);

        config.registerWebSocketHandlers(registry);

        verify(registry).addHandler(handler, "/ws/agent-fte");
        verify(registration).setAllowedOrigins("*");
    }
}
