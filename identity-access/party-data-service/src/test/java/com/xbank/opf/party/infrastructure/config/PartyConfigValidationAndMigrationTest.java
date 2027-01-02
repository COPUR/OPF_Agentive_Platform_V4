package com.xbank.opf.party.infrastructure.config;

import com.mongodb.MongoClientSettings;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.OpenFinanceSecurityProperties;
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

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@ExtendWith(OutputCaptureExtension.class)
class PartyConfigValidationAndMigrationTest {

    @Configuration
    static class EmptyMigrationCheckConfig {
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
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
    void startupFailsFastWhenSecurityConsentCapacityOrKeycloakConfigIsInvalid() throws Exception {
        Class<?> legacyBinding = Class.forName(
                "com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig$SecurityPropertiesBinding"
        );
        assertNull(legacyBinding.getAnnotation(ConfigurationProperties.class));

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.security.issuer= ",
                        "opf.party.capacity.mongo-max-pool-size=0",
                        "opf.consent.default-ttl-minutes=0",
                        "opf.idp.provider=keycloak",
                        "opf.keycloak.admin-base-url= "
                )
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Expected startup failure for invalid party config");
                    assertInstanceOf(
                            BindValidationException.class,
                            rootCause(context.getStartupFailure()),
                            () -> "Expected BindValidationException root cause, got: " + context.getStartupFailure()
                    );
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.idp.provider=keycloak",
                        "opf.keycloak.admin-base-url=https://keycloak.internal.test",
                        "opf.keycloak.realm=opf-prod",
                        "opf.keycloak.admin-token=tok",
                        "opf.consent.default-ttl-minutes=30",
                        "opf.party.capacity.mongo-max-pool-size=64"
                )
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    PartyModuleProperties props = context.getBean(PartyModuleProperties.class);
                    assertEquals(64, props.getParty().getCapacity().getMongoMaxPoolSize());
                    assertEquals(30, props.getConsent().getDefaultTtlMinutes());
                    assertEquals("https://keycloak.internal.test", props.getKeycloak().getAdminBaseUrl());
                    assertEquals("opf-prod", props.getKeycloak().getRealm());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    MongoClientSettings.Builder builder = MongoClientSettings.builder();
                    capacityConfig.partyMongoCapacityCustomizer(props).customize(builder);
                    assertEquals(64, builder.build().getConnectionPoolSettings().getMaxSize());

                    ConsentRepositoryPort repo = new ConsentRepositoryPort() {
                        @Override
                        public Consent save(Consent consent) {
                            return consent;
                        }

                        @Override
                        public Optional<Consent> findById(String consentId) {
                            return Optional.empty();
                        }
                    };
                    ConsentManagementService service = capacityConfig.consentManagementService(repo, props);
                    Consent created = service.createConsent("accounts", null);
                    assertEquals(30, java.time.Duration.between(created.createdAt(), created.expiresAt()).toMinutes());
                });
    }

    @Test
    void startupFailsFastWhenConsentRecoveryPolicyConfigIsInvalidAndBindsValidRecoveryProperties() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.consent.recovery.max-attempts=0",
                        "opf.consent.recovery.circuit-failure-threshold=0",
                        "opf.consent.recovery.circuit-open-seconds=0",
                        "opf.consent.recovery.half-open-max-probes=0"
                )
                .run(context -> {
                    assertNotNull(context.getStartupFailure(), "Expected startup failure for invalid recovery config");
                    assertInstanceOf(
                            BindValidationException.class,
                            rootCause(context.getStartupFailure()),
                            () -> "Expected BindValidationException root cause, got: " + context.getStartupFailure()
                    );
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesValidationConfig.class)
                .withPropertyValues(
                        "opf.consent.recovery.max-attempts=4",
                        "opf.consent.recovery.circuit-failure-threshold=5",
                        "opf.consent.recovery.circuit-open-seconds=45",
                        "opf.consent.recovery.half-open-max-probes=2"
                )
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    PartyModuleProperties props = context.getBean(PartyModuleProperties.class);
                    assertEquals(4, props.getConsent().getRecovery().getMaxAttempts());
                    assertEquals(5, props.getConsent().getRecovery().getCircuitFailureThreshold());
                    assertEquals(45L, props.getConsent().getRecovery().getCircuitOpenSeconds());
                    assertEquals(2, props.getConsent().getRecovery().getHalfOpenMaxProbes());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    var useCase = capacityConfig.enforceConsentScopeUseCase(
                            new com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository(),
                            new com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter(),
                            new com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter(),
                            props
                    );
                    assertEquals(3, useCase.getAllRecoveryStatuses().size());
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
