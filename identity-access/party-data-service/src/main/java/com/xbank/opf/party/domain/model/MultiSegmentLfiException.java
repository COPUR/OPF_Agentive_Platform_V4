package com.xbank.opf.party.domain.model;

/**
 * Domain exception for UAE Open Finance v2.1 multi-segment LFI tenant discovery and segment-isolated consents.
 */
public final class MultiSegmentLfiException extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;

    public MultiSegmentLfiException(String errorCode, int httpStatus, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public static MultiSegmentLfiException badRequest(String errorCode, String message) {
        return new MultiSegmentLfiException(errorCode, 400, message);
    }

    public static MultiSegmentLfiException forbidden(String errorCode, String message) {
        return new MultiSegmentLfiException(errorCode, 403, message);
    }

    public static MultiSegmentLfiException notFound(String errorCode, String message) {
        return new MultiSegmentLfiException(errorCode, 404, message);
    }

    public static MultiSegmentLfiException conflict(String errorCode, String message) {
        return new MultiSegmentLfiException(errorCode, 409, message);
    }

    public static MultiSegmentLfiException limitExceeded(String errorCode, String message) {
        return new MultiSegmentLfiException(errorCode, 422, message);
    }

    public static MultiSegmentLfiException disabled(String message) {
        return new MultiSegmentLfiException("MULTI_SEGMENT_DISABLED", 503, message);
    }

    public String errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
