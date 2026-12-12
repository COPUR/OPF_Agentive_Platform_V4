package com.xbank.opf.patterns.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OtelSloAndLogRedactionTest {

    @Test
    void w3cTraceContextPropagatesValidParentAndRejectsInvalidHeaders() {
        String parent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        W3cTraceContext parsed = W3cTraceContext.parseOrCreate(parent);
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", parsed.traceId());
        assertEquals("00f067aa0ba902b7", parsed.spanId());

        W3cTraceContext child = parsed.newChildSpan();
        assertEquals(parsed.traceId(), child.traceId());
        assertNotEquals(parsed.spanId(), child.spanId());
        assertTrue(child.toTraceparent().startsWith("00-4bf92f3577b34da6a3ce929d0e0e4736-"));

        assertThrows(IllegalArgumentException.class, () -> W3cTraceContext.parseStrict("invalid-header"));
        assertThrows(
                IllegalArgumentException.class,
                () -> W3cTraceContext.parseStrict("00-00000000000000000000000000000000-00f067aa0ba902b7-01")
        );

        OtelSpanTelemetryRecorder recorder = new OtelSpanTelemetryRecorder();
        OtelSpanRecord span = recorder.recordModelRouteSpan(
                child,
                "gpt-4o-mini",
                140L,
                true,
                new BigDecimal("0.0025"),
                "Customer IBAN AE070331234567890123456 Bearer synth_bearer_placeholder"
        );
        assertEquals(child.traceId(), span.traceId());
        assertFalse(span.sanitizedSummary().contains("AE070331234567890123456"));
        assertFalse(span.sanitizedSummary().contains("synth_bearer_placeholder"));
    }

    @Test
    void modelRouteSloEvaluatorDetectsBreachesAndComputesP95() {
        ModelRouteSloPolicy policy = new ModelRouteSloPolicy("gpt-4o-mini", 500L, 0.95d, new BigDecimal("0.05"));
        ModelRouteSloEvaluator evaluator = new ModelRouteSloEvaluator(policy);

        for (int i = 0; i < 19; i++) {
            evaluator.record("gpt-4o-mini", 120L + i * 5L, true, new BigDecimal("0.01"));
        }
        evaluator.record("gpt-4o-mini", 420L, true, new BigDecimal("0.02"));
        ModelRouteSloEvaluation healthy = evaluator.evaluate("gpt-4o-mini");
        assertTrue(healthy.sloMet());
        assertEquals(20, healthy.sampleCount());
        assertTrue(healthy.p95LatencyMs() <= 500L);
        assertEquals(1.0d, healthy.availabilityRatio(), 0.0001);

        evaluator.record("gpt-4o-mini", 950L, false, new BigDecimal("0.08"));
        evaluator.record("gpt-4o-mini", 1100L, false, new BigDecimal("0.09"));
        ModelRouteSloEvaluation breached = evaluator.evaluate("gpt-4o-mini");
        assertFalse(breached.sloMet());
        assertTrue(breached.breachReasons().stream().anyMatch(r -> r.contains("p95LatencyMs")));
        assertTrue(breached.breachReasons().stream().anyMatch(r -> r.contains("availability")));
    }

    @Test
    void runtimeLogbackConverterScrubsSensitivePiiAndTokensWhilePreservingTraceIds() {
        LoggerContext context = new LoggerContext();
        LogbackMDCAdapter mdcAdapter = new LogbackMDCAdapter();
        context.setMDCAdapter(mdcAdapter);
        PatternLayout layout = new PatternLayout();
        layout.setContext(context);
        layout.getInstanceConverterMap().put("redactedMsg", RedactingMessageConverter.class.getName());
        layout.setPattern("%level trace=%X{traceId:-none} span=%X{spanId:-none} - %redactedMsg");
        layout.start();

        Logger logger = context.getLogger("com.xbank.opf.runtime.AuditTest");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setContext(context);
        appender.start();
        logger.addAppender(appender);

        mdcAdapter.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
        mdcAdapter.put("spanId", "00f067aa0ba902b7");
        final String formatted;
        final String syntheticBearer = "eyJhbGciOiJSUzI1NiJ9" + ".placeholder.sig";
        final String syntheticPassword = "SyntheticPassValue987";
        try {
            logger.info(
                    "Dispatched payment iban=AE070331234567890123456 eid=784-1988-1234567-1 Authorization: Bearer "
                            + syntheticBearer + " password=" + syntheticPassword
            );
            List<ILoggingEvent> events = appender.list;
            assertEquals(1, events.size());
            formatted = layout.doLayout(events.get(0));
        } finally {
            mdcAdapter.clear();
        }
        assertTrue(formatted.contains("trace=4bf92f3577b34da6a3ce929d0e0e4736"));
        assertTrue(formatted.contains("span=00f067aa0ba902b7"));
        assertFalse(formatted.contains("AE070331234567890123456"));
        assertFalse(formatted.contains("784-1988-1234567-1"));
        assertFalse(formatted.contains("eyJhbGciOiJSUzI1NiJ9"));
        assertFalse(formatted.contains(syntheticPassword));
        assertTrue(formatted.contains("[REDACTED_IBAN]"));
        assertTrue(formatted.contains("[REDACTED_EID]"));
        assertTrue(formatted.contains("[REDACTED_SECRET]"));
    }

    @Test
    void validatesObservabilityInputsAndEmptySloState() {
        W3cTraceContext root = W3cTraceContext.parseOrCreate("   ");
        assertTrue(root.toTraceparent().startsWith("00-"));
        assertEquals("", new RedactingMessageConverter().convert(null));
        assertEquals("", OtelSpanTelemetryRecorder.redact(null));

        assertThrows(IllegalArgumentException.class, () -> new W3cTraceContext("ff", root.traceId(), root.spanId(), "01"));
        assertThrows(IllegalArgumentException.class, () -> W3cTraceContext.parseStrict(" "));

        ModelRouteSloEvaluator emptyEval = new ModelRouteSloEvaluator(
                new ModelRouteSloPolicy("claude-sonnet", 400L, 0.99d, new BigDecimal("0.05"))
        );
        ModelRouteSloEvaluation baseline = emptyEval.evaluate("claude-sonnet");
        assertTrue(baseline.sloMet());
        assertEquals(0, baseline.sampleCount());
        assertThrows(IllegalArgumentException.class, () -> new ModelRouteSloPolicy(" ", 100L, 0.9d, BigDecimal.ONE));
    }
}
