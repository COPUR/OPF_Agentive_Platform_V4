package com.xbank.opf.party.domain.model;

/**
 * Normalized outcome classification for completed TPP API calls.
 */
public enum MeteringCallOutcome {
    SUCCESS,
    CLIENT_ERROR,
    SERVER_ERROR;

    public static MeteringCallOutcome fromStatusCode(int statusCode) {
        if (statusCode >= 200 && statusCode <= 399) {
            return SUCCESS;
        }
        if (statusCode >= 400 && statusCode <= 499) {
            return CLIENT_ERROR;
        }
        if (statusCode >= 500 && statusCode <= 599) {
            return SERVER_ERROR;
        }
        throw ApiUsageMeteringException.badRequest(
                "INVALID_METERING_EVENT",
                "Unsupported HTTP status code for API metering: " + statusCode
        );
    }
}
