package com.xbank.opf.patterns.fte.integration.adapter.out;

import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import com.xbank.opf.patterns.fte.integration.port.out.JiraHitlLedgerPort;
import com.xbank.opf.patterns.fte.integration.port.out.JiraHitlLedgerResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;
import java.util.UUID;

@Component
public class WebClientJiraHitlLedgerAdapter implements JiraHitlLedgerPort {

    private final WebClient webClient;
    private final String bearerToken;
    private final boolean dryRun;

    @Autowired
    public WebClientJiraHitlLedgerAdapter(
            WebClient.Builder webClientBuilder,
            AiPatternsModuleProperties properties
    ) {
        this(
                webClientBuilder,
                properties.getIntegrations().getJira().getUrl(),
                properties.getIntegrations().getJira().getToken(),
                properties.getIntegrations().getJira().isDryRun()
        );
    }

    public WebClientJiraHitlLedgerAdapter(
            WebClient.Builder webClientBuilder,
            String baseUrl,
            String bearerToken,
            boolean dryRun
    ) {
        this.webClient = webClientBuilder.baseUrl(baseUrl).build();
        this.bearerToken = bearerToken;
        this.dryRun = dryRun;
    }

    @Override
    public JiraHitlLedgerResult recordHitlDecision(
            AgentIdentityProfile agentIdentity,
            String projectKey,
            String summary,
            String details
    ) {
        ExternalIntegrationSupport.requireRole(agentIdentity, "ROLE_JIRA_CREATE");
        String safeProject = ExternalIntegrationSupport.requireNonBlank(projectKey, "projectKey");
        String safeSummary = ExternalIntegrationSupport.sanitize(ExternalIntegrationSupport.requireNonBlank(summary, "summary"));
        String safeDetails = ExternalIntegrationSupport.sanitize(details);

        if (dryRun) {
            return new JiraHitlLedgerResult(safeProject, "DRYRUN-JIRA-" + UUID.randomUUID().toString().substring(0, 8), true);
        }

        Map<String, Object> payload = Map.of(
                "fields", Map.of(
                        "project", Map.of("key", safeProject),
                        "summary", safeSummary,
                        "description", safeDetails,
                        "issuetype", Map.of("name", "Task")
                )
        );
        String body = ExternalIntegrationSupport.postJson(webClient, "/issue", bearerToken, payload, "Failed to record Jira HITL ledger entry");
        return new JiraHitlLedgerResult(safeProject, body == null ? "" : body, false);
    }
}
