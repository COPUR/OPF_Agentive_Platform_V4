package com.xbank.opf.acl.domain.model;

import java.util.List;

public record ProviderEntitlement(
        String subjectId,
        String tier,
        List<String> scopes
) {
    public ProviderEntitlement {
        scopes = scopes == null ? List.of() : List.copyOf(scopes);
    }
}
