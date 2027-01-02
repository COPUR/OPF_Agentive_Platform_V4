package com.xbank.opf.party.infrastructure.config;

import com.xbank.opf.party.domain.model.ApertaRoadmapPolicy;
import com.xbank.opf.party.domain.model.ApertaSpecificationStatus;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectEnvironment;
import com.xbank.opf.party.domain.model.PaymentInputValidationPolicy;
import com.xbank.opf.party.infrastructure.config.security.OpenFinanceSecurityProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Single validated configuration loader for the party-data-service module.
 */
@Validated
@ConfigurationProperties(prefix = "opf")
public class PartyModuleProperties {

    @NotNull
    @Valid
    private final OpenFinanceSecurityProperties security = new OpenFinanceSecurityProperties();

    @NotNull
    @Valid
    private final Party party = new Party();

    @NotNull
    @Valid
    private final Consent consent = new Consent();

    @NotNull
    @Valid
    private final Idp idp = new Idp();

    @NotNull
    @Valid
    private final Keycloak keycloak = new Keycloak();

    @NotNull
    @Valid
    private final Aisp aisp = new Aisp();

    @NotNull
    @Valid
    private final Vrp vrp = new Vrp();

    @NotNull
    @Valid
    private final Bulk bulk = new Bulk();

    @NotNull
    @Valid
    private final Insurance insurance = new Insurance();

    @NotNull
    @Valid
    private final Fx fx = new Fx();

    @NotNull
    @Valid
    private final Webhooks webhooks = new Webhooks();

    @NotNull
    @Valid
    private final TrustFrameworkDcr dcr = new TrustFrameworkDcr();

    @NotNull
    @Valid
    private final Dashboard dashboard = new Dashboard();

    @NotNull
    @Valid
    private final Conformance conformance = new Conformance();

    @NotNull
    @Valid
    private final OzoneConnect ozoneConnect = new OzoneConnect();

    @NotNull
    @Valid
    private final ApertaRoadmap apertaRoadmap = new ApertaRoadmap();

    @NotNull
    @Valid
    private final ConsentObservability consentObservability = new ConsentObservability();

    @NotNull
    @Valid
    private final ConsentIdempotency consentIdempotency = new ConsentIdempotency();

    @NotNull
    @Valid
    private final PaymentBindingObservability paymentBindingObservability = new PaymentBindingObservability();

    @NotNull
    @Valid
    private final PaymentInputValidation paymentInputValidation = new PaymentInputValidation();

    public OpenFinanceSecurityProperties getSecurity() {
        return security;
    }

    public Party getParty() {
        return party;
    }

    public Consent getConsent() {
        return consent;
    }

    public Idp getIdp() {
        return idp;
    }

    public Keycloak getKeycloak() {
        return keycloak;
    }

    public Aisp getAisp() {
        return aisp;
    }

    public Vrp getVrp() {
        return vrp;
    }

    public Bulk getBulk() {
        return bulk;
    }

    public Insurance getInsurance() {
        return insurance;
    }

    public Fx getFx() {
        return fx;
    }

    public Webhooks getWebhooks() {
        return webhooks;
    }

    public TrustFrameworkDcr getDcr() {
        return dcr;
    }

    public Dashboard getDashboard() {
        return dashboard;
    }

    public Conformance getConformance() {
        return conformance;
    }

    public OzoneConnect getOzoneConnect() {
        return ozoneConnect;
    }

    public ApertaRoadmap getApertaRoadmap() {
        return apertaRoadmap;
    }

    public ConsentObservability getConsentObservability() {
        return consentObservability;
    }

    public ConsentIdempotency getConsentIdempotency() {
        return consentIdempotency;
    }

    public PaymentBindingObservability getPaymentBindingObservability() {
        return paymentBindingObservability;
    }

    public PaymentInputValidation getPaymentInputValidation() {
        return paymentInputValidation;
    }

    @AssertTrue(message = "opf.keycloak.admin-base-url must not be blank when opf.idp.provider=keycloak")
    public boolean isKeycloakConfigValid() {
        return !"keycloak".equalsIgnoreCase(idp.getProvider())
                || (keycloak.getAdminBaseUrl() != null && !keycloak.getAdminBaseUrl().isBlank());
    }

    public static class Party {
        @NotNull
        @Valid
        private final Capacity capacity = new Capacity();

        public Capacity getCapacity() {
            return capacity;
        }
    }

    public static class Capacity {
        @Min(1)
        private int mongoMaxPoolSize = 40;

        public int getMongoMaxPoolSize() {
            return mongoMaxPoolSize;
        }

        public void setMongoMaxPoolSize(int mongoMaxPoolSize) {
            this.mongoMaxPoolSize = mongoMaxPoolSize;
        }
    }

    public static class Consent {
        @Min(1)
        private long defaultTtlMinutes = 15;

        public long getDefaultTtlMinutes() {
            return defaultTtlMinutes;
        }

        public void setDefaultTtlMinutes(long defaultTtlMinutes) {
            this.defaultTtlMinutes = defaultTtlMinutes;
        }
    }

    public static class Idp {
        @NotNull
        @Pattern(regexp = "local|keycloak", message = "opf.idp.provider must be 'local' or 'keycloak'")
        private String provider = "local";

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }
    }

    public static class Keycloak {
        private String adminBaseUrl = "";

        @NotBlank
        private String realm = "opf";

        private String adminToken = "";

        private String adminTokenFile = "";

        public String getAdminBaseUrl() {
            return adminBaseUrl;
        }

        public void setAdminBaseUrl(String adminBaseUrl) {
            this.adminBaseUrl = adminBaseUrl;
        }

        public String getRealm() {
            return realm;
        }

        public void setRealm(String realm) {
            this.realm = realm;
        }

        public String getAdminToken() {
            return adminToken;
        }

        public void setAdminToken(String adminToken) {
            this.adminToken = adminToken;
        }

        public String getAdminTokenFile() {
            return adminTokenFile;
        }

        public void setAdminTokenFile(String adminTokenFile) {
            this.adminTokenFile = adminTokenFile;
        }
    }

    public static class Aisp {
        @Min(1)
        @Max(200)
        private int maxPageSize = 50;

        public int getMaxPageSize() {
            return maxPageSize;
        }

        public void setMaxPageSize(int maxPageSize) {
            this.maxPageSize = maxPageSize;
        }
    }

    public static class Vrp {
        private boolean enabled = true;

        @Min(1)
        @Max(200)
        private int maxPageSize = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxPageSize() {
            return maxPageSize;
        }

        public void setMaxPageSize(int maxPageSize) {
            this.maxPageSize = maxPageSize;
        }
    }

    public static class Bulk {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }
    }

    public static class Insurance {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }
    }

    public static class Fx {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        @NotNull
        private BigDecimal hitlThresholdAmount = new BigDecimal("50000.00");

        @NotNull
        private BigDecimal maxSingleAmount = new BigDecimal("250000.00");

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }

        public BigDecimal getHitlThresholdAmount() {
            return hitlThresholdAmount;
        }

        public void setHitlThresholdAmount(BigDecimal hitlThresholdAmount) {
            this.hitlThresholdAmount = hitlThresholdAmount;
        }

        public BigDecimal getMaxSingleAmount() {
            return maxSingleAmount;
        }

        public void setMaxSingleAmount(BigDecimal maxSingleAmount) {
            this.maxSingleAmount = maxSingleAmount;
        }
    }

    public static class Webhooks {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        @Min(1)
        @Max(10)
        private int maxRetryAttempts = 3;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }

        public int getMaxRetryAttempts() {
            return maxRetryAttempts;
        }

        public void setMaxRetryAttempts(int maxRetryAttempts) {
            this.maxRetryAttempts = maxRetryAttempts;
        }
    }

    public static class TrustFrameworkDcr {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }
    }

    public static class Dashboard {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }
    }

    public static class Conformance {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }
    }

    public static class OzoneConnect {
        private boolean enabled = false;

        @NotNull
        private OzoneConnectEnvironment environment = OzoneConnectEnvironment.PRE_PRODUCTION;

        @NotNull
        private List<String> allowedEgressIps = new ArrayList<>(
                List.of(OzoneConnectAllowlistPolicy.NEBRAS_PRE_PRODUCTION_EGRESS_IP)
        );

        @NotNull
        private List<String> temporaryTesterIps = new ArrayList<>();

        private boolean requireEdgeGatewayIsolation = false;

        private boolean requireApiHubPinning = false;

        @NotNull
        private List<String> pinnedApiHubSubjects = new ArrayList<>(
                List.of("CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE")
        );

        @NotNull
        private List<String> pinnedApiHubJwtSubjects = new ArrayList<>(
                List.of("nebras-api-hub-c4")
        );

        @NotNull
        private List<@NotBlank String> protectedPathPrefixes = new ArrayList<>(
                List.of("/open-banking/", "/souq/", "/ozone-connect/")
        );

        @Min(1)
        @Max(500)
        private int maxAuditItems = 50;

        @AssertTrue(message = "opf.ozone-connect.allowed-egress-ips must be non-empty valid host IPv4 addresses matching the configured environment")
        public boolean isOzoneConnectAllowlistValid() {
            if (!enabled) {
                return allowedEgressIps.stream().allMatch(ip -> ip == null || ip.isBlank() || OzoneConnectAllowlistPolicy.isStrictHostIpv4(ip))
                        && temporaryTesterIps.stream().allMatch(ip -> ip == null || ip.isBlank() || OzoneConnectAllowlistPolicy.isStrictHostIpv4(ip));
            }
            List<String> nonBlank = allowedEgressIps == null
                    ? List.of()
                    : allowedEgressIps.stream().filter(ip -> ip != null && !ip.isBlank()).toList();
            if (nonBlank.isEmpty()) {
                return false;
            }
            for (String ip : nonBlank) {
                if (!OzoneConnectAllowlistPolicy.isStrictHostIpv4(ip)) {
                    return false;
                }
            }
            for (String testerIp : temporaryTesterIps) {
                if (testerIp == null || testerIp.isBlank() || !OzoneConnectAllowlistPolicy.isStrictHostIpv4(testerIp)) {
                    return false;
                }
            }
            List<String> normalized = nonBlank.stream().map(OzoneConnectAllowlistPolicy::normalizeHostIpv4).toList();
            if (environment == OzoneConnectEnvironment.PRODUCTION
                    && normalized.contains(OzoneConnectAllowlistPolicy.NEBRAS_PRE_PRODUCTION_EGRESS_IP)
                    && !normalized.contains(OzoneConnectAllowlistPolicy.NEBRAS_PRODUCTION_EGRESS_IP)) {
                return false;
            }
            if (environment == OzoneConnectEnvironment.PRE_PRODUCTION
                    && normalized.contains(OzoneConnectAllowlistPolicy.NEBRAS_PRODUCTION_EGRESS_IP)
                    && !normalized.contains(OzoneConnectAllowlistPolicy.NEBRAS_PRE_PRODUCTION_EGRESS_IP)) {
                return false;
            }
            return true;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public OzoneConnectEnvironment getEnvironment() {
            return environment;
        }

        public void setEnvironment(OzoneConnectEnvironment environment) {
            this.environment = environment;
        }

        public List<String> getAllowedEgressIps() {
            return allowedEgressIps;
        }

        public void setAllowedEgressIps(List<String> allowedEgressIps) {
            this.allowedEgressIps = allowedEgressIps == null ? new ArrayList<>() : new ArrayList<>(allowedEgressIps);
        }

        public List<String> getTemporaryTesterIps() {
            return temporaryTesterIps;
        }

        public void setTemporaryTesterIps(List<String> temporaryTesterIps) {
            this.temporaryTesterIps = temporaryTesterIps == null ? new ArrayList<>() : new ArrayList<>(temporaryTesterIps);
        }

        public boolean isRequireEdgeGatewayIsolation() {
            return requireEdgeGatewayIsolation;
        }

        public void setRequireEdgeGatewayIsolation(boolean requireEdgeGatewayIsolation) {
            this.requireEdgeGatewayIsolation = requireEdgeGatewayIsolation;
        }

        public boolean isRequireApiHubPinning() {
            return requireApiHubPinning;
        }

        public void setRequireApiHubPinning(boolean requireApiHubPinning) {
            this.requireApiHubPinning = requireApiHubPinning;
        }

        public List<String> getPinnedApiHubSubjects() {
            return pinnedApiHubSubjects;
        }

        public void setPinnedApiHubSubjects(List<String> pinnedApiHubSubjects) {
            this.pinnedApiHubSubjects = pinnedApiHubSubjects == null ? new ArrayList<>() : new ArrayList<>(pinnedApiHubSubjects);
        }

        public List<String> getPinnedApiHubJwtSubjects() {
            return pinnedApiHubJwtSubjects;
        }

        public void setPinnedApiHubJwtSubjects(List<String> pinnedApiHubJwtSubjects) {
            this.pinnedApiHubJwtSubjects = pinnedApiHubJwtSubjects == null ? new ArrayList<>() : new ArrayList<>(pinnedApiHubJwtSubjects);
        }

        public List<String> getProtectedPathPrefixes() {
            return protectedPathPrefixes;
        }

        public void setProtectedPathPrefixes(List<String> protectedPathPrefixes) {
            this.protectedPathPrefixes = protectedPathPrefixes == null ? new ArrayList<>() : new ArrayList<>(protectedPathPrefixes);
        }

        public int getMaxAuditItems() {
            return maxAuditItems;
        }

        public void setMaxAuditItems(int maxAuditItems) {
            this.maxAuditItems = maxAuditItems;
        }
    }

    public static class ApertaRoadmap {
        private boolean enabled = true;

        @NotNull
        private ApertaSpecificationStatus specificationStatus =
                ApertaSpecificationStatus.ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC;

        private boolean implementationEnabled = false;

        private String publicSpecificationUri = "";

        private String publicSpecificationSha256 = "";

        @NotNull
        private List<@NotBlank String> participatingJurisdictions = new ArrayList<>(
                List.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB")
        );

        @Min(1)
        @Max(500)
        private int maxItems = 50;

        @AssertTrue(message = "opf.aperta-roadmap.implementation-enabled cannot be true without RATIFIED_PUBLIC_TECHNICAL_SPEC, an HTTPS specification URI, and a valid 64-hex SHA-256 digest")
        public boolean isApertaSpecificationGateValid() {
            if (participatingJurisdictions == null || participatingJurisdictions.isEmpty()) {
                return false;
            }
            if (!implementationEnabled) {
                if (specificationStatus == ApertaSpecificationStatus.RATIFIED_PUBLIC_TECHNICAL_SPEC) {
                    return ApertaRoadmapPolicy.isHttpsUri(publicSpecificationUri)
                            && ApertaRoadmapPolicy.isValidSha256Hex(publicSpecificationSha256);
                }
                return true;
            }
            return specificationStatus == ApertaSpecificationStatus.RATIFIED_PUBLIC_TECHNICAL_SPEC
                    && ApertaRoadmapPolicy.isHttpsUri(publicSpecificationUri)
                    && ApertaRoadmapPolicy.isValidSha256Hex(publicSpecificationSha256);
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public ApertaSpecificationStatus getSpecificationStatus() {
            return specificationStatus;
        }

        public void setSpecificationStatus(ApertaSpecificationStatus specificationStatus) {
            this.specificationStatus = specificationStatus;
        }

        public boolean isImplementationEnabled() {
            return implementationEnabled;
        }

        public void setImplementationEnabled(boolean implementationEnabled) {
            this.implementationEnabled = implementationEnabled;
        }

        public String getPublicSpecificationUri() {
            return publicSpecificationUri;
        }

        public void setPublicSpecificationUri(String publicSpecificationUri) {
            this.publicSpecificationUri = publicSpecificationUri == null ? "" : publicSpecificationUri;
        }

        public String getPublicSpecificationSha256() {
            return publicSpecificationSha256;
        }

        public void setPublicSpecificationSha256(String publicSpecificationSha256) {
            this.publicSpecificationSha256 = publicSpecificationSha256 == null ? "" : publicSpecificationSha256;
        }

        public List<String> getParticipatingJurisdictions() {
            return participatingJurisdictions;
        }

        public void setParticipatingJurisdictions(List<String> participatingJurisdictions) {
            this.participatingJurisdictions = participatingJurisdictions == null
                    ? new ArrayList<>()
                    : new ArrayList<>(participatingJurisdictions);
        }

        public int getMaxItems() {
            return maxItems;
        }

        public void setMaxItems(int maxItems) {
            this.maxItems = maxItems;
        }
    }

    public static class ConsentObservability {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxRecentFailures = 50;

        private double alertDenialRateThreshold = 0.25d;

        @Min(1)
        @Max(1000)
        private int minAlertSamples = 4;

        @AssertTrue(message = "opf.consent-observability.alert-denial-rate-threshold must be between 0.0 and 1.0")
        public boolean isAlertDenialRateThresholdValid() {
            return !Double.isNaN(alertDenialRateThreshold)
                    && alertDenialRateThreshold >= 0.0d
                    && alertDenialRateThreshold <= 1.0d;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxRecentFailures() {
            return maxRecentFailures;
        }

        public void setMaxRecentFailures(int maxRecentFailures) {
            this.maxRecentFailures = maxRecentFailures;
        }

        public double getAlertDenialRateThreshold() {
            return alertDenialRateThreshold;
        }

        public void setAlertDenialRateThreshold(double alertDenialRateThreshold) {
            this.alertDenialRateThreshold = alertDenialRateThreshold;
        }

        public int getMinAlertSamples() {
            return minAlertSamples;
        }

        public void setMinAlertSamples(int minAlertSamples) {
            this.minAlertSamples = minAlertSamples;
        }
    }

    public static class ConsentIdempotency {
        private boolean enabled = true;

        @Min(1)
        @Max(100000)
        private int maxEntries = 10000;

        @Min(1)
        @Max(604800)
        private long ttlSeconds = 86400L;

        private boolean requireKeyForRevocation = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(int maxEntries) {
            this.maxEntries = maxEntries;
        }

        public long getTtlSeconds() {
            return ttlSeconds;
        }

        public void setTtlSeconds(long ttlSeconds) {
            this.ttlSeconds = ttlSeconds;
        }

        public boolean isRequireKeyForRevocation() {
            return requireKeyForRevocation;
        }

        public void setRequireKeyForRevocation(boolean requireKeyForRevocation) {
            this.requireKeyForRevocation = requireKeyForRevocation;
        }
    }

    public static class PaymentBindingObservability {
        private boolean enabled = true;

        @Min(1)
        @Max(500)
        private int maxRecentFailures = 50;

        private double alertDenialRateThreshold = 0.25d;

        @Min(1)
        @Max(1000)
        private int minAlertSamples = 4;

        @AssertTrue(message = "opf.payment-binding-observability.alert-denial-rate-threshold must be between 0.0 and 1.0")
        public boolean isAlertDenialRateThresholdValid() {
            return !Double.isNaN(alertDenialRateThreshold)
                    && alertDenialRateThreshold >= 0.0d
                    && alertDenialRateThreshold <= 1.0d;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxRecentFailures() {
            return maxRecentFailures;
        }

        public void setMaxRecentFailures(int maxRecentFailures) {
            this.maxRecentFailures = maxRecentFailures;
        }

        public double getAlertDenialRateThreshold() {
            return alertDenialRateThreshold;
        }

        public void setAlertDenialRateThreshold(double alertDenialRateThreshold) {
            this.alertDenialRateThreshold = alertDenialRateThreshold;
        }

        public int getMinAlertSamples() {
            return minAlertSamples;
        }

        public void setMinAlertSamples(int minAlertSamples) {
            this.minAlertSamples = minAlertSamples;
        }
    }

    public static class PaymentInputValidation {
        private boolean enabled = true;

        @Min(16)
        @Max(256)
        private int maxConsentIdLength = 128;

        @Min(16)
        @Max(256)
        private int maxIdempotencyKeyLength = 128;

        @Min(16)
        @Max(256)
        private int maxInteractionIdLength = 128;

        @NotNull
        private BigDecimal maxPaymentAmount = new BigDecimal("1000000.00");

        @Min(0)
        @Max(4)
        private int maxAmountScale = 2;

        private boolean requireIbanChecksum = true;

        @NotNull
        private List<String> allowedCurrencies = new ArrayList<>(
                List.of("AED", "USD", "EUR", "GBP", "SAR", "BHD", "KWD", "OMR", "QAR")
        );

        private boolean strictTraceparent = false;

        @AssertTrue(message = "opf.payment-input-validation.max-payment-amount must be > 0 and <= 100000000.00 and allowed-currencies must contain valid 3-letter ISO 4217 codes")
        public boolean isPaymentInputPolicyValid() {
            if (maxPaymentAmount == null
                    || maxPaymentAmount.compareTo(BigDecimal.ZERO) <= 0
                    || maxPaymentAmount.compareTo(PaymentInputValidationPolicy.HARD_MAX_PAYMENT_AMOUNT) > 0) {
                return false;
            }
            if (allowedCurrencies == null || allowedCurrencies.isEmpty()) {
                return false;
            }
            for (String currency : allowedCurrencies) {
                if (!PaymentInputValidationPolicy.isAsciiIso4217Code(currency)) {
                    return false;
                }
            }
            return true;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxConsentIdLength() {
            return maxConsentIdLength;
        }

        public void setMaxConsentIdLength(int maxConsentIdLength) {
            this.maxConsentIdLength = maxConsentIdLength;
        }

        public int getMaxIdempotencyKeyLength() {
            return maxIdempotencyKeyLength;
        }

        public void setMaxIdempotencyKeyLength(int maxIdempotencyKeyLength) {
            this.maxIdempotencyKeyLength = maxIdempotencyKeyLength;
        }

        public int getMaxInteractionIdLength() {
            return maxInteractionIdLength;
        }

        public void setMaxInteractionIdLength(int maxInteractionIdLength) {
            this.maxInteractionIdLength = maxInteractionIdLength;
        }

        public BigDecimal getMaxPaymentAmount() {
            return maxPaymentAmount;
        }

        public void setMaxPaymentAmount(BigDecimal maxPaymentAmount) {
            this.maxPaymentAmount = maxPaymentAmount;
        }

        public int getMaxAmountScale() {
            return maxAmountScale;
        }

        public void setMaxAmountScale(int maxAmountScale) {
            this.maxAmountScale = maxAmountScale;
        }

        public boolean isRequireIbanChecksum() {
            return requireIbanChecksum;
        }

        public void setRequireIbanChecksum(boolean requireIbanChecksum) {
            this.requireIbanChecksum = requireIbanChecksum;
        }

        public List<String> getAllowedCurrencies() {
            return allowedCurrencies;
        }

        public void setAllowedCurrencies(List<String> allowedCurrencies) {
            this.allowedCurrencies = allowedCurrencies == null
                    ? new ArrayList<>()
                    : new ArrayList<>(allowedCurrencies);
        }

        public boolean isStrictTraceparent() {
            return strictTraceparent;
        }

        public void setStrictTraceparent(boolean strictTraceparent) {
            this.strictTraceparent = strictTraceparent;
        }
    }
}
