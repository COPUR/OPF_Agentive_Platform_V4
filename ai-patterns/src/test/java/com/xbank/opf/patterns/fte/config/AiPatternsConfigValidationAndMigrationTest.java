package com.xbank.opf.patterns.fte.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@ExtendWith(OutputCaptureExtension.class)
class AiPatternsConfigValidationAndMigrationTest {

    @Configuration
    static class EmptyMigrationCheckConfig {
    }

    @Configuration
    @EnableConfigurationProperties(AiPatternsModuleProperties.class)
    static class PropertiesValidationConfig {
    }

    @Test
    void propertiesMigratorReportsZeroDeprecatedOrRenamedKeys(CapturedOutput output) {
        try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(EmptyMigrationCheckConfig.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off", "spring.main.log-startup-info=false")
                .run()) {
            String logs = output.getAll();
            assertFalse(
                    logs.contains("The use of configuration keys"),
                    () -> "Expected zero deprecated/renamed properties from PropertiesMigrationListener, found:\n" + logs
            );
            assertFalse(
                    logs.contains("spring.data.mongodb.uri"),
                    () -> "Expected no deprecated spring.data.mongodb.uri in migrator output:\n" + logs
            );
        }
    }

    @Test
    void startupFailsFastWhenConsolidatedConfigIsInvalid() {
        assertNull(FteProperties.class.getAnnotation(ConfigurationProperties.class));

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.fte.capacity.websocket-max-concurrent-tasks=0",
                        "opf.fte.capacity.temporal-max-concurrent-activities=0",
                        "opf.fte.economics.initial-budget=-1.00",
                        "opf.fte.kafka.execute-topic= ",
                        "opf.events.topic.ingestion-dlt= ",
                        "opf.semantic-cache.vector-dimensions=0",
                        "opf.integrations.jira.url= "
                )
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Expected startup failure for invalid opf config");
                    assertInstanceOf(
                            BindValidationException.class,
                            rootCause(context.getStartupFailure()),
                            () -> "Expected BindValidationException root cause, got: " + context.getStartupFailure()
                    );
                });
    }

    @Test
    void bindsValidatedAiPatternsConfigAndWiringBeans() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(FteCapacityConfig.class)
                .withPropertyValues(
                        "opf.fte.capacity.websocket-max-concurrent-tasks=24",
                        "opf.fte.capacity.temporal-max-concurrent-activities=12",
                        "opf.fte.economics.initial-budget=150.00",
                        "opf.semantic-cache.vector-dimensions=128",
                        "opf.events.topic.ingestion=opf.in",
                        "opf.events.topic.ingestion-dlt=opf.dlt",
                        "opf.integrations.jira.url=https://jira.internal.test",
                        "opf.integrations.github.url=https://github.internal.test",
                        "opf.integrations.slack.url=https://slack.internal.test",
                        "opf.integrations.confluence.url=https://confluence.internal.test"
                )
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    AiPatternsModuleProperties props = context.getBean(AiPatternsModuleProperties.class);
                    FteProperties fte = context.getBean(FteProperties.class);
                    Semaphore bulkhead = context.getBean("fteTemporalActivityBulkhead", Semaphore.class);

                    assertEquals(24, fte.getCapacity().getWebsocketMaxConcurrentTasks());
                    assertEquals(12, bulkhead.availablePermits());
                    assertEquals(new BigDecimal("150.00"), fte.getEconomics().getInitialBudget());
                    assertEquals(128, props.getSemanticCache().getVectorDimensions());
                    assertEquals("opf.in", props.getEvents().getTopic().getIngestion());
                    assertEquals("opf.dlt", props.getEvents().getTopic().getIngestionDlt());
                    assertEquals("https://jira.internal.test", props.getIntegrations().getJira().getUrl());
                    assertEquals("https://github.internal.test", props.getIntegrations().getGithub().getUrl());
                    assertEquals("https://slack.internal.test", props.getIntegrations().getSlack().getUrl());
                    assertEquals("https://confluence.internal.test", props.getIntegrations().getConfluence().getUrl());
                });
    }

    private static Throwable rootCause(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor.getCause() != null) {
            cursor = cursor.getCause();
        }
        return cursor;
    }
}
