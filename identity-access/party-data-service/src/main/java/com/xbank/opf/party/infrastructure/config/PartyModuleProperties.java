package com.xbank.opf.party.infrastructure.config;

import com.xbank.opf.party.infrastructure.config.security.OpenFinanceSecurityProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.Set;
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
    private final OzoneSlo ozoneSlo = new OzoneSlo();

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

    public OzoneSlo getOzoneSlo() {
        return ozoneSlo;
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

    public static class OzoneSlo {
        private boolean enabled = true;

        @Min(1)
        @Max(100000)
        private int maxSamples = 5000;

        @Min(1)
        @Max(1000)
        private int maxAlerts = 200;

        @DecimalMin("0.01")
        @DecimalMax("100.0")
        private double minAvailabilityPct = 99.50;

        @Min(1)
        @Max(60000)
        private long maxP95ResponseTimeMs = 750L;

        @DecimalMin("0.0")
        @DecimalMax("100.0")
        private double maxErrorRatePct = 0.50;

        @DecimalMin("0.01")
        @DecimalMax("100.0")
        private double minDataQualityPct = 99.90;

        @NotEmpty
        private Set<@NotBlank String> operatorIdentityTypes = Set.of("INTERNAL_OPERATOR");

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMaxSamples() {
            return maxSamples;
        }

        public void setMaxSamples(int maxSamples) {
            this.maxSamples = maxSamples;
        }

        public int getMaxAlerts() {
            return maxAlerts;
        }

        public void setMaxAlerts(int maxAlerts) {
            this.maxAlerts = maxAlerts;
        }

        public double getMinAvailabilityPct() {
            return minAvailabilityPct;
        }

        public void setMinAvailabilityPct(double minAvailabilityPct) {
            this.minAvailabilityPct = minAvailabilityPct;
        }

        public long getMaxP95ResponseTimeMs() {
            return maxP95ResponseTimeMs;
        }

        public void setMaxP95ResponseTimeMs(long maxP95ResponseTimeMs) {
            this.maxP95ResponseTimeMs = maxP95ResponseTimeMs;
        }

        public double getMaxErrorRatePct() {
            return maxErrorRatePct;
        }

        public void setMaxErrorRatePct(double maxErrorRatePct) {
            this.maxErrorRatePct = maxErrorRatePct;
        }

        public double getMinDataQualityPct() {
            return minDataQualityPct;
        }

        public void setMinDataQualityPct(double minDataQualityPct) {
            this.minDataQualityPct = minDataQualityPct;
        }

        public Set<String> getOperatorIdentityTypes() {
            return operatorIdentityTypes;
        }

        public void setOperatorIdentityTypes(Set<String> operatorIdentityTypes) {
            this.operatorIdentityTypes = operatorIdentityTypes == null
                    ? Set.of()
                    : Set.copyOf(operatorIdentityTypes);
        }
    }
}
