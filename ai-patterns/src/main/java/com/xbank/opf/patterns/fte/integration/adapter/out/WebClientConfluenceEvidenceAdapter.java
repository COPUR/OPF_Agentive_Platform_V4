package com.xbank.opf.patterns.fte.integration.adapter.out;

import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import com.xbank.opf.patterns.fte.integration.port.out.ConfluenceEvidencePort;
import com.xbank.opf.patterns.fte.integration.port.out.ConfluencePublicationResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class WebClientConfluenceEvidenceAdapter implements ConfluenceEvidencePort {

    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");

    private final WebClient webClient;
    private final String bearerToken;
    private final boolean dryRun;

    @Autowired
    public WebClientConfluenceEvidenceAdapter(
            WebClient.Builder webClientBuilder,
            AiPatternsModuleProperties properties
    ) {
        this(
                webClientBuilder,
                properties.getIntegrations().getConfluence().getUrl(),
                properties.getIntegrations().getConfluence().getToken(),
                properties.getIntegrations().getConfluence().isDryRun()
        );
    }

    public WebClientConfluenceEvidenceAdapter(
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
    public ConfluencePublicationResult publishEvidencePack(
            AgentIdentityProfile agentIdentity,
            String spaceKey,
            String title,
            String traceId,
            List<String> artifactRefs,
            String summaryBody
    ) {
        ExternalIntegrationSupport.requireRole(agentIdentity, "ROLE_CONFLUENCE_PUBLISH");
        String safeSpace = ExternalIntegrationSupport.requireNonBlank(spaceKey, "spaceKey");
        String safeTitle = ExternalIntegrationSupport.sanitize(ExternalIntegrationSupport.requireNonBlank(title, "title"));
        String safeTrace = ExternalIntegrationSupport.sanitize(ExternalIntegrationSupport.requireNonBlank(traceId, "traceId"));
        String safeBody = ExternalIntegrationSupport.sanitize(summaryBody);

        if (dryRun) {
            return new ConfluencePublicationResult(safeSpace, "DRYRUN-CONF-" + UUID.randomUUID().toString().substring(0, 8), true);
        }

        Map<String, Object> payload = Map.of(
                "type", "page",
                "title", safeTitle,
                "space", Map.of("key", safeSpace),
                "metadata", Map.of("traceId", safeTrace, "artifacts", artifactRefs == null ? List.of() : artifactRefs),
                "body", Map.of("storage", Map.of("value", safeBody, "representation", "storage"))
        );
        String body = ExternalIntegrationSupport.postJson(webClient, "/content", bearerToken, payload, "Failed to publish Confluence evidence pack");
        return new ConfluencePublicationResult(safeSpace, extractId(body), false);
    }

    private static String extractId(String responseBody) {
        if (responseBody == null) {
            return "";
        }
        Matcher matcher = ID_PATTERN.matcher(responseBody);
        return matcher.find() ? matcher.group(1) : responseBody;
    }
}
