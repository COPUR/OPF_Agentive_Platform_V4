package com.xbank.opf.patterns.fte.integration.adapter.out;

import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import com.xbank.opf.patterns.fte.integration.port.out.SlackNotificationPort;
import com.xbank.opf.patterns.fte.integration.port.out.SlackNotificationResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;
import java.util.UUID;

@Component
public class WebClientSlackNotificationAdapter implements SlackNotificationPort {

    private final WebClient webClient;
    private final String bearerToken;
    private final boolean dryRun;

    @Autowired
    public WebClientSlackNotificationAdapter(
            WebClient.Builder webClientBuilder,
            AiPatternsModuleProperties properties
    ) {
        this(
                webClientBuilder,
                properties.getIntegrations().getSlack().getUrl(),
                properties.getIntegrations().getSlack().getToken(),
                properties.getIntegrations().getSlack().isDryRun()
        );
    }

    public WebClientSlackNotificationAdapter(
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
    public SlackNotificationResult sendNotification(
            AgentIdentityProfile agentIdentity,
            String channel,
            String traceId,
            String message
    ) {
        ExternalIntegrationSupport.requireRole(agentIdentity, "ROLE_SLACK_NOTIFY");
        String safeChannel = ExternalIntegrationSupport.requireNonBlank(channel, "channel");
        String safeTrace = ExternalIntegrationSupport.sanitize(ExternalIntegrationSupport.requireNonBlank(traceId, "traceId"));
        String safeMsg = ExternalIntegrationSupport.sanitize(ExternalIntegrationSupport.requireNonBlank(message, "message"));

        if (dryRun) {
            return new SlackNotificationResult(safeChannel, true, true, "DRYRUN-SLACK-" + UUID.randomUUID().toString().substring(0, 8));
        }

        Map<String, Object> payload = Map.of(
                "channel", safeChannel,
                "text", "[trace=" + safeTrace + "] " + safeMsg
        );
        String body = ExternalIntegrationSupport.postJson(webClient, "/chat.postMessage", bearerToken, payload, "Failed to post Slack HITL notification");
        return new SlackNotificationResult(safeChannel, true, false, body == null ? "" : body);
    }
}
