package com.xbank.opf.acl.domain.model;

public class BaaSProviderTechnicalException extends RuntimeException {
    private final String errorCode;

    public BaaSProviderTechnicalException(String errorCode, String message) {
        super(message);
        this.errorCode = normalize(errorCode);
    }

    public String errorCode() {
        return errorCode;
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "BAAS_TECHNICAL_FAILURE";
        }
        return value.trim();
    }
}
