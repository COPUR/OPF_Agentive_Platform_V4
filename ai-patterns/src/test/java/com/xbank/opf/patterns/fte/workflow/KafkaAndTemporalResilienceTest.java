package com.xbank.opf.patterns.fte.workflow;

import com.xbank.opf.patterns.fte.AgentFteKafkaListener;
import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.config.FteProperties;
import com.xbank.opf.patterns.fte.economics.FteCostOptimizer;
import com.xbank.opf.patterns.fte.integration.adapter.in.AgentIngestionKafkaListener;
import com.xbank.opf.patterns.harness.AiDataSanitizer;
import com.xbank.opf.patterns.harness.MemoryBank;
import com.xbank.opf.patterns.harness.ModelAgnosticHarness;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowException;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class KafkaAndTemporalResilienceTest {

    @Test
    void temporalWorkflowCompensatesCompletedStagesInReverseOrderWhenPublicationFails() {
        TestWorkflowEnvironment testEnv = TestWorkflowEnvironment.newInstance();
        try {
            Worker worker = testEnv.newWorker("TEST_COMPENSATION_QUEUE");
            worker.registerWorkflowImplementationTypes(SdlcArchitectureWorkflowImpl.class);

            List<String> compensations = new ArrayList<>();
            SdlcArchitectureActivities failingActivities = new SdlcArchitectureActivities() {
                @Override public String executeIngestion(String jiraPrdInput) { return "ctx"; }
                @Override public String createTraceabilityRegister(String ingestedContext) { return "trace"; }
                @Override public String executeBusinessArchitecture(String ingestedContext) { return "biz"; }
                @Override public String executeTopology(String ingestedContext) { return "topo"; }
                @Override public String executeOpfMicroserviceArchitecture(String architectureContext) { return "svc"; }
                @Override public String executeDataArchitecture(String microserviceDesign) { return "data"; }
                @Override public String executeSreArchitecture(String operationalContext) { return "sre"; }
                @Override public String executeDevSecOps(String technicalContext) { return "sec"; }
                @Override public String executeCompliance(String complianceContext) { return "comp"; }
                @Override public String createArchitectureDecisions(String decisionContext) { return "adr"; }
                @Override public String createTddHexagonalImplementationPlan(String designContext) { return "tdd"; }
                @Override public String coordinateSlackCollaboration(String summary) { return "slack-msg-1"; }
                @Override public String requestHitlJiraApproval(String approvalContext) { return "jira-tick-1"; }
                @Override
                public String publishConfluenceDocumentation(String approvedDocsContext) {
                    throw new IllegalStateException("confluence outage");
                }
                @Override public String updateDeploymentSkillsAndMemory(String finalContext) { return "mem"; }
            };

            SdlcCompensationActivities compensationActivities = (stage, artifactRef) ->
                    compensations.add(stage + ":" + artifactRef);

            worker.registerActivitiesImplementations(failingActivities, compensationActivities);
            testEnv.start();

            SdlcArchitectureWorkflow workflow = testEnv.getWorkflowClient().newWorkflowStub(
                    SdlcArchitectureWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue("TEST_COMPENSATION_QUEUE").build()
            );

            assertThrows(WorkflowException.class, () -> workflow.executeEndToEndArchitecture("PRD-1"));
            assertFalse(compensations.isEmpty(), "Expected Temporal Saga compensation to execute");
            assertEquals("jira-approval:jira-tick-1", compensations.get(0));
            assertEquals("slack-collaboration:slack-msg-1", compensations.get(1));
        } finally {
            testEnv.close();
        }
    }

    @Test
    void manualAckCommitsOnlyOnSuccessAndRoutesFailuresToDeadLetterTopic() {
        FteHarnessCoordinator okCoordinator = new FteHarnessCoordinator(
                mock(ModelAgnosticHarness.class),
                mock(FteCostOptimizer.class),
                new FteProperties(),
                mock(MemoryBank.class),
                mock(WorkflowClient.class)
        ) {
            @Override
            public String dispatchTask(AgentFteRole role, String prompt) {
                return "ok-result";
            }
        };

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        AgentIngestionKafkaListener listener = new AgentIngestionKafkaListener(
                okCoordinator,
                new AiDataSanitizer(),
                kafkaTemplate,
                "cbuae.openfinance.events.dlt"
        );

        AtomicBoolean acked = new AtomicBoolean(false);
        Acknowledgment ack = () -> acked.set(true);
        listener.consumeOpenFinanceEventWithAck("{\"type\":\"ConsentCreated\",\"iban\":\"AE070331234567890123456\"}", ack);
        assertTrue(acked.get());
        verify(kafkaTemplate, never()).send(eq("cbuae.openfinance.events.dlt"), any());

        FteHarnessCoordinator failingCoordinator = new FteHarnessCoordinator(
                mock(ModelAgnosticHarness.class),
                mock(FteCostOptimizer.class),
                new FteProperties(),
                mock(MemoryBank.class),
                mock(WorkflowClient.class)
        ) {
            @Override
            public String dispatchTask(AgentFteRole role, String prompt) {
                throw new IllegalArgumentException("poison pill");
            }
        };
        AgentIngestionKafkaListener failingListener = new AgentIngestionKafkaListener(
                failingCoordinator,
                new AiDataSanitizer(),
                kafkaTemplate,
                "cbuae.openfinance.events.dlt"
        );
        AtomicBoolean failedAcked = new AtomicBoolean(false);
        assertThrows(
                IllegalArgumentException.class,
                () -> failingListener.consumeOpenFinanceEventWithAck("bad-payload", () -> failedAcked.set(true))
        );
        assertFalse(failedAcked.get());
        verify(kafkaTemplate, never()).send(eq("cbuae.openfinance.events.dlt"), any());

        AtomicBoolean dltAcked = new AtomicBoolean(false);
        failingListener.handleDeadLetter("bad-payload", "poison pill", () -> dltAcked.set(true));
        assertTrue(dltAcked.get());
        verify(kafkaTemplate, org.mockito.Mockito.times(1)).send(eq("cbuae.openfinance.events.dlt"), any(Map.class));
    }

    @Test
    void fteListenerAndCompensationImplementationCommitAndDeduplicateIdempotently() {
        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(
                mock(ModelAgnosticHarness.class),
                mock(FteCostOptimizer.class),
                new FteProperties(),
                mock(MemoryBank.class),
                mock(WorkflowClient.class)
        ) {
            @Override
            public String dispatchTask(AgentFteRole role, String prompt) {
                return "fte-ok";
            }
        };
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        AgentFteKafkaListener fteListener = new AgentFteKafkaListener(coordinator, kafkaTemplate, new FteProperties());
        AtomicBoolean fteAcked = new AtomicBoolean(false);
        fteListener.consumeTask(
                Map.of("role", "AUTONOMOUS_INGESTION", "prompt", "validate contract", "correlationId", "corr-ack"),
                () -> fteAcked.set(true)
        );
        assertTrue(fteAcked.get());

        SdlcCompensationActivitiesImpl compensationImpl = new SdlcCompensationActivitiesImpl();
        compensationImpl.compensateWorkflowStep("jira-approval", "JIRA-42");
        compensationImpl.compensateWorkflowStep("jira-approval", "JIRA-42");
        assertEquals(1, compensationImpl.getCompensatedKeys().size());
        assertTrue(compensationImpl.getCompensatedKeys().contains("jira-approval:JIRA-42"));
    }

    @Test
    void ingestionRetryableTopicUsesSpringKafka4BackOffConfig() throws NoSuchMethodException {
        Method method = AgentIngestionKafkaListener.class.getMethod(
                "consumeOpenFinanceEventWithAck", String.class, Acknowledgment.class);
        RetryableTopic retryable = method.getAnnotation(RetryableTopic.class);
        assertNotNull(retryable);
        assertEquals("3", retryable.attempts());
        assertEquals("false", retryable.autoCreateTopics());
        assertEquals(1000L, retryable.backOff().delay());
        assertEquals(2.0d, retryable.backOff().multiplier());
    }
}
