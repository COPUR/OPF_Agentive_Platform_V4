package com.xbank.opf.acl.application.port.in;

final class AclCommandValidation {
    private AclCommandValidation() {
    }

    static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    static void requireNonNegativeEpoch(long epoch) {
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch cannot be negative");
        }
    }
}
