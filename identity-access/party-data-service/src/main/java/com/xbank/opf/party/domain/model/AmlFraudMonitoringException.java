package com.xbank.opf.party.domain.model;

/**
 * Domain exception for UAE Open Finance v2.1 AML/fraud risk indicator evaluation and compliance response hooks.
 */
public final class AmlFraudMonitoringException extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;

    public AmlFraudMonitoringException(String errorCode, int httpStatus, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public static AmlFraudMonitoringException badRequest(String errorCode, String message) {
        return new AmlFraudMonitoringException(errorCode, 400, message);
    }

    public static AmlFraudMonitoringException notFound(String errorCode, String message) {
        return new AmlFraudMonitoringException(errorCode, 404, message);
    }

    public static AmlFraudMonitoringException conflict(String errorCode, String message) {
        return new AmlFraudMonitoringException(errorCode, 409, message);
    }

    public static AmlFraudMonitoringException limitExceeded(String errorCode, String message) {
        return new AmlFraudMonitoringException(errorCode, 422, message);
    }

    public static AmlFraudMonitoringException disabled(String message) {
        return new AmlFraudMonitoringException("AML_FRAUD_MONITORING_DISABLED", 503, message);
    }

    public String errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
