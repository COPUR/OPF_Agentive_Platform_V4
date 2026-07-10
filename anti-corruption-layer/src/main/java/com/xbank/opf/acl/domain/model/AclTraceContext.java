package com.xbank.opf.acl.domain.model;

public record AclTraceContext(String traceId, String interactionId, long epoch) {
    public AclTraceContext {
        traceId = normalize(traceId, "trace-unknown");
        interactionId = normalize(interactionId, "interaction-unknown");
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch cannot be negative");
        }
    }

    public static AclTraceContext unknown() {
        return new AclTraceContext("trace-unknown", "interaction-unknown", 0);
    }

    private static String normalize(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }
}
