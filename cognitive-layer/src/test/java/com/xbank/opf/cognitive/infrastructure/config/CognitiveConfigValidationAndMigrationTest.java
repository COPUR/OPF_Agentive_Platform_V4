package com.xbank.opf.cognitive.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@ExtendWith(OutputCaptureExtension.class)
class CognitiveConfigValidationAndMigrationTest {

    @Configuration
    static class EmptyMigrationCheckConfig {
    }

    @Configuration
    @EnableConfigurationProperties(CognitiveModuleProperties.class)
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
        }
    }

    @Test
    void startupFailsFastOnInvalidCognitiveConfigAndBindsValidDefaults() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.cognitive.capacity.max-workflow-threads=0",
                        "opf.temporal.target= ",
                        "opf.temporal.task-queues.open-finance="
                )
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Expected startup failure for invalid cognitive config");
                    assertInstanceOf(
                            BindValidationException.class,
                            rootCause(context.getStartupFailure()),
                            () -> "Expected BindValidationException root cause, got: " + context.getStartupFailure()
                    );
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    CognitiveModuleProperties props = context.getBean(CognitiveModuleProperties.class);
                    assertEquals(200, props.getCognitive().getCapacity().getMaxWorkflowThreads());
                    assertEquals("127.0.0.1:7233", props.getTemporal().getTarget());
                    assertEquals("OPEN_FINANCE_QUEUE", props.getTemporal().getTaskQueues().getOpenFinance());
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
