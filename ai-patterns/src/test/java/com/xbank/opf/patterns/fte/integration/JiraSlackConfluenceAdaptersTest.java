package com.xbank.opf.patterns.fte.integration;

import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import com.xbank.opf.patterns.fte.integration.adapter.out.WebClientConfluenceEvidenceAdapter;
import com.xbank.opf.patterns.fte.integration.adapter.out.WebClientJiraHitlLedgerAdapter;
import com.xbank.opf.patterns.fte.integration.adapter.out.WebClientSlackNotificationAdapter;
import com.xbank.opf.patterns.fte.integration.port.out.ConfluencePublicationResult;
import com.xbank.opf.patterns.fte.integration.port.out.JiraHitlLedgerResult;
import com.xbank.opf.patterns.fte.integration.port.out.SlackNotificationResult;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraSlackConfluenceAdaptersTest {

    private MockWebServer mockWebServer;

    @BeforeEach
    void setUp() throws IOException {
        mockWebServer = new MockWebServer();
        mockWebServer.start();
    }

    @AfterEach
    void tearDown() throws IOException {
        mockWebServer.shutdown();
    }

    @Test
    void jiraHitlLedgerAdapterRecordsApprovalRedactsPiiAndSupportsDryRun() throws Exception {
        String baseUrl = mockWebServer.url("/").toString();
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"id\":\"4201\",\"key\":\"OPF-999\"}")
                .addHeader("Content-Type", "application/json"));

        WebClientJiraHitlLedgerAdapter adapter = new WebClientJiraHitlLedgerAdapter(
                WebClient.builder(), baseUrl, "synth-jira-token", false
        );
        AgentIdentityProfile agent = new AgentIdentityProfile(
                "fte4@xbank.test", "fte-4", "fte4-gh", "fte4-jira", "/vault/fte4"
        );
        agent.assignRole("ROLE_JIRA_CREATE");

        JiraHitlLedgerResult liveResult = adapter.recordHitlDecision(
                agent,
                "OPF",
                "CAB Approval IBAN AE070331234567890123456",
                "Approved by FDE with trace 00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );
        assertFalse(liveResult.dryRun());
        assertTrue(liveResult.externalRef().contains("OPF-999"));

        RecordedRequest req = mockWebServer.takeRequest();
        assertEquals("/issue", req.getPath());
        String sentBody = req.getBody().readUtf8();
        assertFalse(sentBody.contains("AE070331234567890123456"));
        assertTrue(sentBody.contains("[PII_IBAN_"));

        WebClientJiraHitlLedgerAdapter dryRun = new WebClientJiraHitlLedgerAdapter(
                WebClient.builder(), baseUrl, "", true
        );
        JiraHitlLedgerResult dryRes = dryRun.recordHitlDecision(agent, "OPF", "Summary", "Details");
        assertTrue(dryRes.dryRun());
        assertTrue(dryRes.externalRef().startsWith("DRYRUN-JIRA-"));

        AgentIdentityProfile unauthorized = new AgentIdentityProfile("u@x", "u", "gh", "j", "/v");
        assertThrows(SecurityException.class, () -> adapter.recordHitlDecision(unauthorized, "OPF", "S", "D"));
    }

    @Test
    void slackNotificationAdapterPostsRedactedMessageAndEnforcesRbacAndDryRun() throws Exception {
        String baseUrl = mockWebServer.url("/").toString();
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"ok\":true,\"ts\":\"1734000.001\"}")
                .addHeader("Content-Type", "application/json"));

        WebClientSlackNotificationAdapter adapter = new WebClientSlackNotificationAdapter(
                WebClient.builder(), baseUrl, "synth-slack-token", false
        );
        AgentIdentityProfile agent = new AgentIdentityProfile("fte4@xbank.test", "fte-4", "gh", "jira", "/vault/fte4");
        agent.assignRole("ROLE_SLACK_NOTIFY");

        SlackNotificationResult result = adapter.sendNotification(
                agent,
                "#opf-hitl-alerts",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                "Customer EID 784-1990-1234567-1 requires consent HITL review"
        );
        assertFalse(result.dryRun());
        assertTrue(result.delivered());

        RecordedRequest req = mockWebServer.takeRequest();
        assertEquals("/chat.postMessage", req.getPath());
        String sentBody = req.getBody().readUtf8();
        assertFalse(sentBody.contains("784-1990-1234567-1"));
        assertTrue(sentBody.contains("4bf92f3577b34da6a3ce929d0e0e4736"));

        WebClientSlackNotificationAdapter dryRun = new WebClientSlackNotificationAdapter(
                WebClient.builder(), baseUrl, "", true
        );
        SlackNotificationResult dryRes = dryRun.sendNotification(agent, "#opf-hitl-alerts", "trace-1", "Ready");
        assertTrue(dryRes.dryRun());
        assertTrue(dryRes.delivered());

        AgentIdentityProfile unauthorized = new AgentIdentityProfile("u@x", "u", "gh", "j", "/v");
        assertThrows(SecurityException.class, () -> adapter.sendNotification(unauthorized, "#ch", "t", "msg"));
    }

    @Test
    void confluenceEvidenceAdapterPublishesEvidencePackAndEnforcesRbacAndErrors() throws Exception {
        String baseUrl = mockWebWebServerUrl();
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"id\":\"page-8812\",\"title\":\"OPF Release Evidence\"}")
                .addHeader("Content-Type", "application/json"));

        WebClientConfluenceEvidenceAdapter adapter = new WebClientConfluenceEvidenceAdapter(
                WebClient.builder(), baseUrl, "synth-conf-token", false
        );
        AgentIdentityProfile agent = new AgentIdentityProfile("fte4@xbank.test", "fte-4", "gh", "jira", "/vault/fte4");
        agent.assignRole("ROLE_CONFLUENCE_PUBLISH");

        ConfluencePublicationResult published = adapter.publishEvidencePack(
                agent,
                "OPFARCH",
                "OPF Release Evidence",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                List.of("ADR-0008", "MVP-4"),
                "Clean evidence with IBAN AE070331234567890123456"
        );
        assertFalse(published.dryRun());
        assertEquals("page-8812", published.pageId());

        RecordedRequest req = mockWebServer.takeRequest();
        assertEquals("/content", req.getPath());
        String sentBody = req.getBody().readUtf8();
        assertFalse(sentBody.contains("AE070331234567890123456"));
        assertTrue(sentBody.contains("OPFARCH"));

        mockWebServer.enqueue(new MockResponse().setResponseCode(502));
        assertThrows(
                IllegalStateException.class,
                () -> adapter.publishEvidencePack(agent, "OPFARCH", "Fail", "tr-1", List.of(), "body")
        );

        WebClientConfluenceEvidenceAdapter dryRun = new WebClientConfluenceEvidenceAdapter(
                WebClient.builder(), baseUrl, "", true
        );
        ConfluencePublicationResult dryRes = dryRun.publishEvidencePack(
                agent, "OPFARCH", "Dry Page", "tr-2", List.of("ADR-0001"), "Summary"
        );
        assertTrue(dryRes.dryRun());
        assertTrue(dryRes.pageId().startsWith("DRYRUN-CONF-"));

        AgentIdentityProfile unauthorized = new AgentIdentityProfile("u@x", "u", "gh", "j", "/v");
        assertThrows(
                SecurityException.class,
                () -> adapter.publishEvidencePack(unauthorized, "OPFARCH", "T", "tr", List.of(), "B")
        );
    }

    private String baseUrl() {
        return mockWebServer.url("/").toString();
    }

    private String mockWebWebServerUrl() {
        return baseUrl();
    }
}
