package com.xbank.opf.party.infrastructure.config.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class OpenFinanceSecurityProperties {
    private String issuer = "https://idp.example.xbank.test/realms/opf-v4";
    private String internalAudience = "opf-internal-api";
    private String developerAudience = "opf-developer-api";
    private String openFinanceAudience = "opf-open-finance-api";
    private boolean requireClientBinding = true;
    private boolean requireMtlsHeaderBinding = false;
    private Set<String> allowedMeshSpiffePrincipals = Set.of(
            "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
            "spiffe://cluster.local/ns/opf-sandbox/sa/cognitive-layer",
            "spiffe://cluster.local/ns/opf-sandbox/sa/mediator-layer"
    );
    private List<String> identityTypeClaimNames = new ArrayList<>(
            List.of("opf_identity_type", "identity_type", "client_type")
    );
    private Set<String> internalIdentityTypes = Set.of("INTERNAL_OPERATOR", "LFI", "AGENT_FTE");
    private Set<String> tppIdentityTypes = Set.of("TPP");
    private Set<String> customerIdentityTypes = Set.of("CUSTOMER");

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getInternalAudience() {
        return internalAudience;
    }

    public void setInternalAudience(String internalAudience) {
        this.internalAudience = internalAudience;
    }

    public String getDeveloperAudience() {
        return developerAudience;
    }

    public void setDeveloperAudience(String developerAudience) {
        this.developerAudience = developerAudience;
    }

    public String getOpenFinanceAudience() {
        return openFinanceAudience;
    }

    public void setOpenFinanceAudience(String openFinanceAudience) {
        this.openFinanceAudience = openFinanceAudience;
    }

    public boolean isRequireClientBinding() {
        return requireClientBinding;
    }

    public void setRequireClientBinding(boolean requireClientBinding) {
        this.requireClientBinding = requireClientBinding;
    }

    public List<String> getIdentityTypeClaimNames() {
        return identityTypeClaimNames;
    }

    public void setIdentityTypeClaimNames(List<String> identityTypeClaimNames) {
        this.identityTypeClaimNames = identityTypeClaimNames == null
                ? new ArrayList<>()
                : new ArrayList<>(identityTypeClaimNames);
    }

    public Set<String> getInternalIdentityTypes() {
        return internalIdentityTypes;
    }

    public void setInternalIdentityTypes(Set<String> internalIdentityTypes) {
        this.internalIdentityTypes = internalIdentityTypes;
    }

    public Set<String> getTppIdentityTypes() {
        return tppIdentityTypes;
    }

    public void setTppIdentityTypes(Set<String> tppIdentityTypes) {
        this.tppIdentityTypes = tppIdentityTypes;
    }

    public Set<String> getCustomerIdentityTypes() {
        return customerIdentityTypes;
    }

    public void setCustomerIdentityTypes(Set<String> customerIdentityTypes) {
        this.customerIdentityTypes = customerIdentityTypes;
    }

    public boolean isRequireMtlsHeaderBinding() {
        return requireMtlsHeaderBinding;
    }

    public void setRequireMtlsHeaderBinding(boolean requireMtlsHeaderBinding) {
        this.requireMtlsHeaderBinding = requireMtlsHeaderBinding;
    }

    public Set<String> getAllowedMeshSpiffePrincipals() {
        return allowedMeshSpiffePrincipals;
    }

    public void setAllowedMeshSpiffePrincipals(Set<String> allowedMeshSpiffePrincipals) {
        this.allowedMeshSpiffePrincipals = allowedMeshSpiffePrincipals == null
                ? Set.of()
                : Set.copyOf(allowedMeshSpiffePrincipals);
    }
}
