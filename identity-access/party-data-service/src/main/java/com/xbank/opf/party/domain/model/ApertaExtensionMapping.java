package com.xbank.opf.party.domain.model;

import java.util.Objects;

/**
 * Pure domain mapping of one cross-border interoperability difference to its OPF extension point
 * and BIAN Service Domain Control Record boundary (OPF-77).
 */
public record ApertaExtensionMapping(
        ApertaExtensionDimension dimension,
        String crossBorderDifference,
        String opfExtensionPoint,
        String adapterBoundaryContract,
        String bianServiceDomain
) {
    public ApertaExtensionMapping {
        Objects.requireNonNull(dimension, "dimension must not be null");
        crossBorderDifference = normalize(crossBorderDifference);
        opfExtensionPoint = normalize(opfExtensionPoint);
        adapterBoundaryContract = normalize(adapterBoundaryContract);
        bianServiceDomain = normalize(bianServiceDomain);
    }

    public boolean isComplete() {
        return !crossBorderDifference.isEmpty()
                && !opfExtensionPoint.isEmpty()
                && !adapterBoundaryContract.isEmpty()
                && !bianServiceDomain.isEmpty();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
