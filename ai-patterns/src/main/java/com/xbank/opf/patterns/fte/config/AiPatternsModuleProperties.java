package com.xbank.opf.patterns.fte.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Single validated configuration loader for the ai-patterns module.
 */
@Validated
@ConfigurationProperties(prefix = "opf")
public class AiPatternsModuleProperties {

    @NotNull
    @Valid
    private final FteProperties fte = new FteProperties();

    @NotNull
    @Valid
    private final Events events = new Events();

    @NotNull
    @Valid
    private final SemanticCache semanticCache = new SemanticCache();

    @NotNull
    @Valid
    private final Integrations integrations = new Integrations();

    public FteProperties getFte() {
        return fte;
    }

    public Events getEvents() {
        return events;
    }

    public SemanticCache getSemanticCache() {
        return semanticCache;
    }

    public Integrations getIntegrations() {
        return integrations;
    }

    public static class Events {
        @NotNull
        @Valid
        private final Topic topic = new Topic();

        public Topic getTopic() {
            return topic;
        }
    }

    public static class Topic {
        @NotBlank
        private String ingestion = "cbuae.openfinance.events";

        @NotBlank
        private String ingestionDlt = "cbuae.openfinance.events.dlt";

        public String getIngestion() {
            return ingestion;
        }

        public void setIngestion(String ingestion) {
            this.ingestion = ingestion;
        }

        public String getIngestionDlt() {
            return ingestionDlt;
        }

        public void setIngestionDlt(String ingestionDlt) {
            this.ingestionDlt = ingestionDlt;
        }
    }

    public static class SemanticCache {
        @Min(1)
        private int vectorDimensions = 64;

        public int getVectorDimensions() {
            return vectorDimensions;
        }

        public void setVectorDimensions(int vectorDimensions) {
            this.vectorDimensions = vectorDimensions;
        }
    }

    public static class Integrations {
        @NotNull
        @Valid
        private final ExternalEndpoint jira = new ExternalEndpoint("https://xbank.atlassian.net/rest/api/3");

        @NotNull
        @Valid
        private final Github github = new Github();

        @NotNull
        @Valid
        private final ExternalEndpoint slack = new ExternalEndpoint("https://slack.com/api");

        @NotNull
        @Valid
        private final ExternalEndpoint confluence = new ExternalEndpoint("https://xbank.atlassian.net/wiki/rest/api");

        public ExternalEndpoint getJira() {
            return jira;
        }

        public Github getGithub() {
            return github;
        }

        public ExternalEndpoint getSlack() {
            return slack;
        }

        public ExternalEndpoint getConfluence() {
            return confluence;
        }
    }

    public static class ExternalEndpoint {
        @NotBlank
        private String url;

        private String token = "";

        private boolean dryRun = true;

        public ExternalEndpoint() {
        }

        public ExternalEndpoint(String defaultUrl) {
            this.url = defaultUrl;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public boolean isDryRun() {
            return dryRun;
        }

        public void setDryRun(boolean dryRun) {
            this.dryRun = dryRun;
        }
    }

    public static class Github {
        @NotBlank
        private String url = "https://api.github.com";

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }
    }
}
