package com.xbank.opf.patterns.observability;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * Records OTel-aligned spans and scrubs PII/tokens from any free-text summary attributes.
 */
@Component
public class OtelSpanTelemetryRecorder {

    private static final Pattern IBAN_PATTERN = Pattern.compile("\\bAE\\d{21}\\b");
    private static final Pattern EID_PATTERN = Pattern.compile("\\b784-\\d{4}-\\d{7}-\\d\\b");
    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(Bearer\\s+[A-Za-z0-9._~+/=-]+|secret_tok_[A-Za-z0-9_-]+|AIza[0-9A-Za-z_-]+|(?:apiKey|password|secret)\\s*=\\s*\\S+)"
    );

    private final List<OtelSpanRecord> spans = new CopyOnWriteArrayList<>();

    public OtelSpanRecord recordModelRouteSpan(
            W3cTraceContext context,
            String modelRoute,
            long latencyMs,
            boolean success,
            BigDecimal costUsd,
            String summary
    ) {
        Objects.requireNonNull(context, "W3cTraceContext is required");
        OtelSpanRecord span = new OtelSpanRecord(
                context.traceId(),
                context.spanId(),
                modelRoute,
                latencyMs,
                success,
                costUsd,
                redact(summary),
                Instant.now()
        );
        spans.add(span);
        return span;
    }

    public List<OtelSpanRecord> recordedSpans() {
        return List.copyOf(spans);
    }

    public static String redact(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw == null ? "" : raw;
        }
        String scrubbed = IBAN_PATTERN.matcher(raw).replaceAll("[REDACTED_IBAN]");
        scrubbed = EID_PATTERN.matcher(scrubbed).replaceAll("[REDACTED_EID]");
        return SECRET_PATTERN.matcher(scrubbed).replaceAll("[REDACTED_SECRET]");
    }
}
