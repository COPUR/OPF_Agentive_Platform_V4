package com.xbank.opf.patterns.observability;

import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.IThrowableProxy;

/**
 * Runtime Logback converter that redacts regulated PII and credentials inside exception stacktraces/messages.
 */
public class RedactingThrowableConverter extends ThrowableProxyConverter {

    @Override
    protected String throwableProxyToString(IThrowableProxy tp) {
        return OtelSpanTelemetryRecorder.redact(super.throwableProxyToString(tp));
    }
}
