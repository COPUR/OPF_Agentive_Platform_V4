package com.xbank.opf.party.infrastructure.config;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.port.in.EvaluateOzoneConnectNetworkPolicyUseCase;
import com.xbank.opf.party.application.port.in.ManageApertaInteroperabilityRoadmapUseCase;
import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.service.AispDataService;
import com.xbank.opf.party.application.service.ApertaInteroperabilityRoadmapService;
import com.xbank.opf.party.application.service.BulkPayrollService;
import com.xbank.opf.party.application.service.ConformanceReleaseService;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.application.service.DashboardTelemetryService;
import com.xbank.opf.party.application.service.FxRemittanceService;
import com.xbank.opf.party.application.service.InsuranceOrchestrationService;
import com.xbank.opf.party.application.service.OzoneConnectNetworkPolicyService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.application.service.TrustFrameworkDcrService;
import com.xbank.opf.party.application.service.VrpBillingService;
import com.xbank.opf.party.application.service.WebhookNotificationService;
import com.xbank.opf.party.domain.model.ApertaRoadmapPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ApertaDesignNoteStorePort;
import com.xbank.opf.party.domain.port.out.ApertaRoadmapAuditPort;
import com.xbank.opf.party.domain.port.out.BulkBatchRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConfirmationOfPayeePort;
import com.xbank.opf.party.domain.port.out.ConformanceRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeIdempotencyPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeObservabilityPort;
import com.xbank.opf.party.domain.port.out.DashboardTelemetryPort;
import com.xbank.opf.party.domain.port.out.FxRepositoryPort;
import com.xbank.opf.party.domain.port.out.InsurancePayloadCipherPort;
import com.xbank.opf.party.domain.port.out.InsuranceRepositoryPort;
import com.xbank.opf.party.domain.port.out.OzoneConnectAllowlistAuditPort;
import com.xbank.opf.party.domain.port.out.OzoneConnectSecurityValidationStorePort;
import com.xbank.opf.party.domain.port.out.PaymentBindingObservabilityPort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.domain.port.out.PaymentIdempotencyPort;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import com.xbank.opf.party.domain.port.out.SoftwareStatementVerifierPort;
import com.xbank.opf.party.domain.port.out.TrustFrameworkRepositoryPort;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import com.xbank.opf.party.domain.port.out.WebhookRepositoryPort;
import com.xbank.opf.party.domain.port.out.WebhookSignerPort;
import com.xbank.opf.party.domain.port.out.WebhookTransportPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentIdempotencyAdapter;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PartyCapacityConfig {

    @Bean
    public MongoClientSettingsBuilderCustomizer partyMongoCapacityCustomizer(PartyModuleProperties properties) {
        return partyMongoCapacityCustomizer(properties.getParty().getCapacity().getMongoMaxPoolSize());
    }

    public MongoClientSettingsBuilderCustomizer partyMongoCapacityCustomizer(int mongoMaxPoolSize) {
        if (mongoMaxPoolSize < 1) {
            throw new IllegalArgumentException("opf.party.capacity.mongo-max-pool-size must be >= 1");
        }
        return builder -> builder.applyToConnectionPoolSettings(pool -> pool.maxSize(mongoMaxPoolSize));
    }

    @Bean
    public ConsentManagementService consentManagementService(
            ConsentRepositoryPort repository,
            PartyModuleProperties properties
    ) {
        return new ConsentManagementService(repository, properties.getConsent().getDefaultTtlMinutes());
    }

    @Bean
    public AispDataService aispDataService(
            ManageConsentUseCase manageConsentUseCase,
            AispDataPort aispDataPort,
            PartyModuleProperties properties
    ) {
        return new AispDataService(manageConsentUseCase, aispDataPort, properties.getAisp().getMaxPageSize());
    }

    @Bean
    public VrpBillingService vrpBillingService(
            ManageConsentUseCase manageConsentUseCase,
            VrpRepositoryPort vrpRepositoryPort,
            PartyModuleProperties properties
    ) {
        return new VrpBillingService(
                manageConsentUseCase,
                vrpRepositoryPort,
                properties.getVrp().getMaxPageSize(),
                properties.getVrp().isEnabled()
        );
    }

    @Bean
    public BulkPayrollService bulkPayrollService(
            ManageConsentUseCase manageConsentUseCase,
            BulkBatchRepositoryPort bulkBatchRepositoryPort,
            ConfirmationOfPayeePort confirmationOfPayeePort,
            PartyModuleProperties properties
    ) {
        return new BulkPayrollService(
                manageConsentUseCase,
                bulkBatchRepositoryPort,
                confirmationOfPayeePort,
                properties.getBulk().getMaxItems(),
                properties.getBulk().isEnabled()
        );
    }

    @Bean
    public InsuranceOrchestrationService insuranceOrchestrationService(
            ManageConsentUseCase manageConsentUseCase,
            InsuranceRepositoryPort insuranceRepositoryPort,
            InsurancePayloadCipherPort insurancePayloadCipherPort,
            PartyModuleProperties properties
    ) {
        return new InsuranceOrchestrationService(
                manageConsentUseCase,
                insuranceRepositoryPort,
                insurancePayloadCipherPort,
                properties.getInsurance().getMaxItems(),
                properties.getInsurance().isEnabled()
        );
    }

    @Bean
    public FxRemittanceService fxRemittanceService(
            ManageConsentUseCase manageConsentUseCase,
            FxRepositoryPort fxRepositoryPort,
            PartyModuleProperties properties
    ) {
        return new FxRemittanceService(
                manageConsentUseCase,
                fxRepositoryPort,
                properties.getFx().getHitlThresholdAmount(),
                properties.getFx().getMaxSingleAmount(),
                properties.getFx().getMaxItems(),
                properties.getFx().isEnabled()
        );
    }

    @Bean
    public WebhookNotificationService webhookNotificationService(
            ManageConsentUseCase manageConsentUseCase,
            WebhookRepositoryPort webhookRepositoryPort,
            WebhookSignerPort webhookSignerPort,
            WebhookTransportPort webhookTransportPort,
            PartyModuleProperties properties
    ) {
        return new WebhookNotificationService(
                manageConsentUseCase,
                webhookRepositoryPort,
                webhookSignerPort,
                webhookTransportPort,
                properties.getWebhooks().getMaxItems(),
                properties.getWebhooks().getMaxRetryAttempts(),
                properties.getWebhooks().isEnabled()
        );
    }

    @Bean
    public TrustFrameworkDcrService trustFrameworkDcrService(
            TrustFrameworkRepositoryPort trustFrameworkRepositoryPort,
            SoftwareStatementVerifierPort softwareStatementVerifierPort,
            PartyModuleProperties properties
    ) {
        return new TrustFrameworkDcrService(
                trustFrameworkRepositoryPort,
                softwareStatementVerifierPort,
                properties.getDcr().getMaxItems(),
                properties.getDcr().isEnabled()
        );
    }

    @Bean
    public DashboardTelemetryService dashboardTelemetryService(
            DashboardTelemetryPort dashboardTelemetryPort,
            PartyModuleProperties properties
    ) {
        return new DashboardTelemetryService(
                dashboardTelemetryPort,
                properties.getDashboard().getMaxItems(),
                properties.getDashboard().isEnabled()
        );
    }

    @Bean
    public ConformanceReleaseService conformanceReleaseService(
            ConformanceRepositoryPort conformanceRepositoryPort,
            PartyModuleProperties properties
    ) {
        return new ConformanceReleaseService(
                conformanceRepositoryPort,
                properties.getConformance().getMaxItems(),
                properties.getConformance().isEnabled()
        );
    }

    @Bean
    public PaymentIdempotencyPort paymentIdempotencyPort(PartyModuleProperties properties) {
        return new InMemoryPaymentIdempotencyAdapter(properties.getPaymentBindingIdempotency().getMaxEntries());
    }

    public BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
            ConsentRepositoryPort consentRepositoryPort,
            PaymentInitiationBindingPort paymentInitiationBindingPort,
            PaymentConsentBindingAuditPort paymentConsentBindingAuditPort,
            PaymentBindingObservabilityPort paymentBindingObservabilityPort,
            PartyModuleProperties properties
    ) {
        return bindPaymentInitiationConsentUseCase(
                consentRepositoryPort,
                paymentInitiationBindingPort,
                paymentConsentBindingAuditPort,
                paymentBindingObservabilityPort,
                paymentIdempotencyPort(properties),
                properties
        );
    }

    @Bean
    public BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
            ConsentRepositoryPort consentRepositoryPort,
            PaymentInitiationBindingPort paymentInitiationBindingPort,
            PaymentConsentBindingAuditPort paymentConsentBindingAuditPort,
            PaymentBindingObservabilityPort paymentBindingObservabilityPort,
            PaymentIdempotencyPort paymentIdempotencyPort,
            PartyModuleProperties properties
    ) {
        PartyModuleProperties.PaymentBindingObservability obs = properties.getPaymentBindingObservability();
        PartyModuleProperties.PaymentBindingIdempotency idem = properties.getPaymentBindingIdempotency();
        return new PaymentInitiationConsentBindingService(
                consentRepositoryPort,
                paymentInitiationBindingPort,
                paymentConsentBindingAuditPort,
                paymentBindingObservabilityPort,
                paymentIdempotencyPort,
                Clock.systemUTC(),
                obs.isEnabled(),
                obs.getMaxRecentFailures(),
                obs.getAlertDenialRateThreshold(),
                obs.getMinAlertSamples(),
                idem.isEnabled(),
                Duration.ofSeconds(idem.getTtlSeconds())
        );
    }

    @Bean
    public ConsentScopeIdempotencyPort consentScopeIdempotencyPort(PartyModuleProperties properties) {
        return new InMemoryConsentScopeIdempotencyAdapter(properties.getConsentIdempotency().getMaxEntries());
    }

    public EnforceConsentScopeUseCase enforceConsentScopeUseCase(
            ConsentRepositoryPort consentRepositoryPort,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort consentScopeAuditPort,
            ConsentScopeObservabilityPort consentScopeObservabilityPort,
            PartyModuleProperties properties
    ) {
        return enforceConsentScopeUseCase(
                consentRepositoryPort,
                aispDataPort,
                consentScopeAuditPort,
                consentScopeObservabilityPort,
                consentScopeIdempotencyPort(properties),
                properties
        );
    }

    @Bean
    public EnforceConsentScopeUseCase enforceConsentScopeUseCase(
            ConsentRepositoryPort consentRepositoryPort,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort consentScopeAuditPort,
            ConsentScopeObservabilityPort consentScopeObservabilityPort,
            ConsentScopeIdempotencyPort consentScopeIdempotencyPort,
            PartyModuleProperties properties
    ) {
        PartyModuleProperties.ConsentObservability obs = properties.getConsentObservability();
        PartyModuleProperties.ConsentIdempotency idem = properties.getConsentIdempotency();
        return new ConsentScopeEnforcementService(
                consentRepositoryPort,
                aispDataPort,
                consentScopeAuditPort,
                consentScopeObservabilityPort,
                consentScopeIdempotencyPort,
                Clock.systemUTC(),
                obs.isEnabled(),
                obs.getMaxRecentFailures(),
                obs.getAlertDenialRateThreshold(),
                obs.getMinAlertSamples(),
                idem.isEnabled(),
                Duration.ofSeconds(idem.getTtlSeconds()),
                idem.isRequireKeyForRevocation()
        );
    }

    @Bean
    public EvaluateOzoneConnectNetworkPolicyUseCase evaluateOzoneConnectNetworkPolicyUseCase(
            PartyModuleProperties properties,
            OzoneConnectAllowlistAuditPort auditPort,
            OzoneConnectSecurityValidationStorePort validationStorePort
    ) {
        PartyModuleProperties.OzoneConnect oc = properties.getOzoneConnect();
        OzoneConnectAllowlistPolicy policy = new OzoneConnectAllowlistPolicy(
                oc.isEnabled(),
                oc.getEnvironment(),
                oc.getAllowedEgressIps().stream()
                        .filter(ip -> ip != null && !ip.isBlank())
                        .collect(Collectors.toCollection(LinkedHashSet::new)),
                oc.getTemporaryTesterIps().stream()
                        .filter(ip -> ip != null && !ip.isBlank())
                        .collect(Collectors.toCollection(LinkedHashSet::new)),
                oc.isRequireEdgeGatewayIsolation(),
                properties.getSecurity().getAllowedMeshSpiffePrincipals(),
                oc.isRequireApiHubPinning(),
                new LinkedHashSet<>(oc.getPinnedApiHubSubjects()),
                new LinkedHashSet<>(oc.getPinnedApiHubJwtSubjects()),
                new LinkedHashSet<>(oc.getProtectedPathPrefixes()),
                oc.getMaxAuditItems()
        );
        return new OzoneConnectNetworkPolicyService(
                policy,
                auditPort,
                validationStorePort,
                Clock.systemUTC()
        );
    }

    @Bean
    public ManageApertaInteroperabilityRoadmapUseCase manageApertaInteroperabilityRoadmapUseCase(
            PartyModuleProperties properties,
            ApertaDesignNoteStorePort noteStorePort,
            ApertaRoadmapAuditPort auditPort
    ) {
        PartyModuleProperties.ApertaRoadmap ar = properties.getApertaRoadmap();
        ApertaRoadmapPolicy policy = new ApertaRoadmapPolicy(
                ar.isEnabled(),
                ar.getSpecificationStatus(),
                ar.isImplementationEnabled(),
                ar.getPublicSpecificationUri(),
                ar.getPublicSpecificationSha256(),
                new LinkedHashSet<>(ar.getParticipatingJurisdictions()),
                ar.getMaxItems()
        );
        return new ApertaInteroperabilityRoadmapService(
                policy,
                noteStorePort,
                auditPort,
                Clock.systemUTC()
        );
    }
}
