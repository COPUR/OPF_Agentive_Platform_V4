package com.xbank.opf.party.domain.model;

public class DashboardTelemetryLimitExceededException extends RuntimeException {
    public DashboardTelemetryLimitExceededException(String message) {
        super(message);
    }
}
