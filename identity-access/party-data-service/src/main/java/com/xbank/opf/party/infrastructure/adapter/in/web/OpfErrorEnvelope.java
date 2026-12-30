package com.xbank.opf.party.infrastructure.adapter.in.web;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * RFC 9457-aligned standardized OPF error envelope with correlation IDs and safe redaction.
 */
public record OpfErrorEnvelope(
        String type,
        String title,
        int status,
        String errorCode,
        String detail,
        String correlationId,
        Instant timestamp
) {
    private static final String BASE_PROBLEM_URI = "https://opf.xbank.internal/problems/";

    public static ProblemDetail toProblemDetail(
            HttpStatus status,
            String problemSlug,
            String title,
            String errorCode,
            String detail,
            String correlationId
    ) {
        String safeCorrelation = (correlationId == null || correlationId.isBlank())
                ? UUID.randomUUID().toString()
                : correlationId;
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setType(URI.create(BASE_PROBLEM_URI + problemSlug));
        pd.setTitle(title);
        pd.setProperty("errorCode", errorCode);
        pd.setProperty("correlationId", safeCorrelation);
        pd.setProperty("timestamp", Instant.now().toString());
        return pd;
    }

    public static OpfErrorEnvelope sanitizeUnexpected(
            String correlationId,
            Throwable ignoredInternalError,
            Instant occurredAt
    ) {
        return new OpfErrorEnvelope(
                BASE_PROBLEM_URI + "internal-gateway-error",
                "Internal Service Error",
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "OPF-GATEWAY-500",
                "Request could not be processed. Quote correlationId to support.",
                (correlationId == null || correlationId.isBlank()) ? UUID.randomUUID().toString() : correlationId,
                occurredAt == null ? Instant.now() : occurredAt
        );
    }
}
