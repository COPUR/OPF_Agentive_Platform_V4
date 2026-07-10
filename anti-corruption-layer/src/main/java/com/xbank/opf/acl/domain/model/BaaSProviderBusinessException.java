package com.xbank.opf.acl.domain.model;

public class BaaSProviderBusinessException extends RuntimeException {
    private final String errorCode;

    public BaaSProviderBusinessException(String errorCode, String message) {
        super(message);
        this.errorCode = normalize(errorCode);
    }

    public String errorCode() {
        return errorCode;
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "BAAS_BUSINESS_REJECTION";
        }
        return value.trim();
    }
}
