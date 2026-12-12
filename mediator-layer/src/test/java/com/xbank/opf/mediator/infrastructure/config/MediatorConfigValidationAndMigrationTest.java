package com.xbank.opf.mediator.infrastructure.config;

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
class MediatorConfigValidationAndMigrationTest {

    @Configuration
    static class EmptyMigrationCheckConfig {
    }

    @Configuration
    @EnableConfigurationProperties(MediatorModuleProperties.class)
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
    void startupFailsFastOnInvalidMediatorConfigAndBindsValidDefaults() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.mediator.capacity.outbox-workers=0",
                        "opf.mediator.persistence.mode=invalid"
                )
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Expected startup failure for invalid mediator config");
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
                    MediatorModuleProperties props = context.getBean(MediatorModuleProperties.class);
                    assertEquals(8, props.getCapacity().getOutboxWorkers());
                    assertEquals("memory", props.getPersistence().getMode());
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
