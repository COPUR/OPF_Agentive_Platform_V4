package com.xbank.opf.patterns.observability;

import java.security.SecureRandom;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable W3C Trace Context ({@code traceparent}) value object supporting propagation and child span creation.
 */
public record W3cTraceContext(
        String version,
        String traceId,
        String spanId,
        String traceFlags
) {
    private static final Pattern TRACEPARENT_PATTERN = Pattern.compile(
            "^([0-9a-f]{2})-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$"
    );
    private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
    private static final String ZERO_SPAN_ID = "0000000000000000";
    private static final SecureRandom RNG = new SecureRandom();

    public W3cTraceContext {
        if (version == null || !version.matches("^[0-9a-f]{2}$") || "ff".equals(version)) {
            throw new IllegalArgumentException("Invalid W3C traceparent version");
        }
        if (traceId == null || !traceId.matches("^[0-9a-f]{32}$") || ZERO_TRACE_ID.equals(traceId)) {
            throw new IllegalArgumentException("Invalid W3C traceId");
        }
        if (spanId == null || !spanId.matches("^[0-9a-f]{16}$") || ZERO_SPAN_ID.equals(spanId)) {
            throw new IllegalArgumentException("Invalid W3C spanId");
        }
        if (traceFlags == null || !traceFlags.matches("^[0-9a-f]{2}$")) {
            throw new IllegalArgumentException("Invalid W3C traceFlags");
        }
    }

    public static W3cTraceContext parseStrict(String traceparent) {
        if (traceparent == null || traceparent.isBlank()) {
            throw new IllegalArgumentException("traceparent header is required");
        }
        Matcher matcher = TRACEPARENT_PATTERN.matcher(traceparent.trim().toLowerCase());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Malformed W3C traceparent header");
        }
        return new W3cTraceContext(matcher.group(1), matcher.group(2), matcher.group(3), matcher.group(4));
    }

    public static W3cTraceContext parseOrCreate(String traceparent) {
        if (traceparent == null || traceparent.isBlank()) {
            return createRoot();
        }
        return parseStrict(traceparent);
    }

    public static W3cTraceContext createRoot() {
        return new W3cTraceContext("00", randomNonZeroHex(16), randomNonZeroHex(8), "01");
    }

    public W3cTraceContext newChildSpan() {
        return new W3cTraceContext(this.version, this.traceId, randomNonZeroHex(8), this.traceFlags);
    }

    public String toTraceparent() {
        return version + "-" + traceId + "-" + spanId + "-" + traceFlags;
    }

    private static String randomNonZeroHex(int bytesLen) {
        byte[] buf = new byte[bytesLen];
        String hex;
        do {
            RNG.nextBytes(buf);
            StringBuilder sb = new StringBuilder(bytesLen * 2);
            for (byte b : buf) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            hex = sb.toString();
        } while (hex.chars().allMatch(c -> c == '0'));
        return hex;
    }
}
