package com.xbank.opf.patterns.observability;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Runtime Logback converter that redacts regulated PII and credentials from log messages.
 */
public class RedactingMessageConverter extends ClassicConverter {

    @Override
    public String convert(ILoggingEvent event) {
        if (event == null) {
            return "";
        }
        return OtelSpanTelemetryRecorder.redact(event.getFormattedMessage());
    }
}
