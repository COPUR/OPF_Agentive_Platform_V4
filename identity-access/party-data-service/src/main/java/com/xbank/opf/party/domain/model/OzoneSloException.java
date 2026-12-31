package com.xbank.opf.party.domain.model;

/**
 * Domain exception for UAE Open Finance v2.1 Ozone Connect SLO monitoring and staged-rollout rollback.
 */
public final class OzoneSloException extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;

    public OzoneSloException(String errorCode, int httpStatus, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public static OzoneSloException badRequest(String errorCode, String message) {
        return new OzoneSloException(errorCode, 400, message);
    }

    public static OzoneSloException limitExceeded(String errorCode, String message) {
        return new OzoneSloException(errorCode, 422, message);
    }

    public static OzoneSloException disabled(String message) {
        return new OzoneSloException("OZONE_SLO_DISABLED", 503, message);
    }

    public String errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
