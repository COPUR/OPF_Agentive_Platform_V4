package com.xbank.opf.acl.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringBootVersion;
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

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(OutputCaptureExtension.class)
class AclConfigValidationAndMigrationTest {

    @Configuration
    static class EmptyMigrationCheckConfig {
    }

    @Configuration
    @EnableConfigurationProperties(AclModuleProperties.class)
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
    void startupFailsFastWhenResilienceOrCapacityConfigIsInvalid() {
        String bootVersion = SpringBootVersion.getVersion();
        assertNotNull(bootVersion, "SpringBootVersion must resolve from spring-boot jar manifest");
        assertTrue(
                bootVersion.compareTo("4.1.3") >= 0,
                () -> "Expected Spring Boot runtime >= 4.1.3, found " + bootVersion
        );
        assertNull(AclResilienceProperties.class.getAnnotation(ConfigurationProperties.class));

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.acl.resilience.silver-copy-fallback-enabled=true",
                        "opf.acl.resilience.provider-timeout=0s",
                        "opf.acl.capacity.bulkhead-max-concurrent-calls=0"
                )
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Expected startup failure for invalid ACL config");
                    assertInstanceOf(
                            BindValidationException.class,
                            rootCause(context.getStartupFailure()),
                            () -> "Expected BindValidationException root cause, got: " + context.getStartupFailure()
                    );
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues("opf.acl.resilience.silver-copy-fallback-enabled=true")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    AclModuleProperties props = context.getBean(AclModuleProperties.class);
                    assertEquals(32, props.getCapacity().getBulkheadMaxConcurrentCalls());
                    AclResilienceProperties resilience = props.toResilienceProperties();
                    assertTrue(resilience.silverCopyFallbackEnabled());
                    assertEquals(Duration.ofMinutes(5), resilience.silverCopyMaxAge());
                    assertEquals(Duration.ofSeconds(2), resilience.providerTimeout());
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
