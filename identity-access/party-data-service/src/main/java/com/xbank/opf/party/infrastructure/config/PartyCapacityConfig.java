package com.xbank.opf.party.infrastructure.config;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.port.in.EvaluateOzoneConnectNetworkPolicyUseCase;
import com.xbank.opf.party.application.port.in.ManageApertaInteroperabilityRoadmapUseCase;
import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.application.port.in.ManageTppSandboxLocalO3UseCase;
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
import com.xbank.opf.party.application.service.TppSandboxLocalO3Service;
import com.xbank.opf.party.application.service.TrustFrameworkDcrService;
import com.xbank.opf.party.application.service.VrpBillingService;
import com.xbank.opf.party.application.service.WebhookNotificationService;
import com.xbank.opf.party.domain.model.ApertaRoadmapPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.model.TppSandboxO3Policy;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ApertaDesignNoteStorePort;
import com.xbank.opf.party.domain.port.out.ApertaRoadmapAuditPort;
import com.xbank.opf.party.domain.port.out.BulkBatchRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConfirmationOfPayeePort;
import com.xbank.opf.party.domain.port.out.ConformanceRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.domain.port.out.DashboardTelemetryPort;
import com.xbank.opf.party.domain.port.out.FxRepositoryPort;
import com.xbank.opf.party.domain.port.out.InsurancePayloadCipherPort;
import com.xbank.opf.party.domain.port.out.InsuranceRepositoryPort;
import com.xbank.opf.party.domain.port.out.OzoneConnectAllowlistAuditPort;
import com.xbank.opf.party.domain.port.out.OzoneConnectSecurityValidationStorePort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import com.xbank.opf.party.domain.port.out.SoftwareStatementVerifierPort;
import com.xbank.opf.party.domain.port.out.TppLocalO3AuditPort;
import com.xbank.opf.party.domain.port.out.TppLocalO3CryptoPort;
import com.xbank.opf.party.domain.port.out.TppLocalO3PreparationStorePort;
import com.xbank.opf.party.domain.port.out.TrustFrameworkRepositoryPort;
import com.xbank.opf.party.domain.port.out.VrpRepositoryPort;
import com.xbank.opf.party.domain.port.out.WebhookRepositoryPort;
import com.xbank.opf.party.domain.port.out.WebhookSignerPort;
import com.xbank.opf.party.domain.port.out.WebhookTransportPort;
import java.time.Clock;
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
    public BindPaymentInitiationConsentUseCase bindPaymentInitiationConsentUseCase(
            ConsentRepositoryPort consentRepositoryPort,
            PaymentInitiationBindingPort paymentInitiationBindingPort,
            PaymentConsentBindingAuditPort paymentConsentBindingAuditPort
    ) {
        return new PaymentInitiationConsentBindingService(
                consentRepositoryPort,
                paymentInitiationBindingPort,
                paymentConsentBindingAuditPort,
                Clock.systemUTC()
        );
    }

    @Bean
    public EnforceConsentScopeUseCase enforceConsentScopeUseCase(
            ConsentRepositoryPort consentRepositoryPort,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort consentScopeAuditPort
    ) {
        return new ConsentScopeEnforcementService(
                consentRepositoryPort,
                aispDataPort,
                consentScopeAuditPort,
                Clock.systemUTC()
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

    @Bean
    public ManageTppSandboxLocalO3UseCase manageTppSandboxLocalO3UseCase(
            PartyModuleProperties properties,
            TppLocalO3CryptoPort cryptoPort,
            TppLocalO3PreparationStorePort storePort,
            TppLocalO3AuditPort auditPort
    ) {
        PartyModuleProperties.TppSandboxO3Local cfg = properties.getTppSandbox().getO3Local();
        TppSandboxO3Policy policy = new TppSandboxO3Policy(
                cfg.isEnabled(),
                cfg.getExecutionMode(),
                cfg.isRejectHostedO3Utils(),
                cfg.getDefaultIssuer(),
                new LinkedHashSet<>(cfg.getSupportedSpecReleases()),
                cfg.getMaxJwtTtlSeconds(),
                cfg.getMaxItems()
        );
        return new TppSandboxLocalO3Service(
                policy,
                cryptoPort,
                storePort,
                auditPort,
                Clock.systemUTC()
        );
    }
}
