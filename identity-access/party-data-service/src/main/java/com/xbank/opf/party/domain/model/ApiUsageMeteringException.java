package com.xbank.opf.party.domain.model;

/**
 * Domain exception for UAE Open Finance v2.1 API usage metering, pricing, and TPP billing reports.
 */
public final class ApiUsageMeteringException extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;

    public ApiUsageMeteringException(String errorCode, int httpStatus, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public static ApiUsageMeteringException badRequest(String errorCode, String message) {
        return new ApiUsageMeteringException(errorCode, 400, message);
    }

    public static ApiUsageMeteringException limitExceeded(String errorCode, String message) {
        return new ApiUsageMeteringException(errorCode, 422, message);
    }

    public static ApiUsageMeteringException disabled(String message) {
        return new ApiUsageMeteringException("METERING_DISABLED", 503, message);
    }

    public String errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
