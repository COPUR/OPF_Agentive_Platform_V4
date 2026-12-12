package com.xbank.opf.patterns.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.encoder.LayoutWrappingEncoder;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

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
                "Customer IBAN AE070331234567890123456 Bearer abc+def/ghi="
        );
        assertEquals(child.traceId(), span.traceId());
        assertFalse(span.sanitizedSummary().contains("AE070331234567890123456"));
        assertFalse(span.sanitizedSummary().contains("abc+def/ghi="));
        assertEquals(1, recorder.recordedSpans().size());
        assertEquals(span.spanId(), recorder.recordedSpans().get(0).spanId());

        OtelSpanRecord nullSummarySpan = new OtelSpanRecord(
                child.traceId(), child.spanId(), "gpt-4o-mini", 10L, true, BigDecimal.ZERO, null, Instant.now()
        );
        assertEquals("", nullSummarySpan.sanitizedSummary());
        assertThrows(IllegalArgumentException.class, () -> new OtelSpanRecord("", "s", "r", 1L, true, BigDecimal.ZERO, "", Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> new OtelSpanRecord("t", "", "r", 1L, true, BigDecimal.ZERO, "", Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> new OtelSpanRecord("t", "s", "", 1L, true, BigDecimal.ZERO, "", Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> new OtelSpanRecord("t", "s", "r", -1L, true, BigDecimal.ZERO, "", Instant.now()));
    }

    @Test
    void modelRouteSloEvaluatorDetectsLatencyAvailabilityAndCostBreaches() {
        ModelRouteSloPolicy policy = new ModelRouteSloPolicy("gpt-4o-mini", 500L, 0.95d, new BigDecimal("0.05"));
        ModelRouteSloEvaluator evaluator = new ModelRouteSloEvaluator(policy);

        for (int i = 0; i < 19; i++) {
            evaluator.record("gpt-4o-mini", 120L + i * 5L, true, new BigDecimal("0.01"));
        }
        evaluator.record("gpt-4o-mini", 420L, true, new BigDecimal("0.02"));
        ModelRouteSloEvaluation healthy = evaluator.evaluate("gpt-4o-mini");
        assertTrue(healthy.sloMet());
        assertEquals(20, healthy.sampleCount());
        assertEquals(210L, healthy.p95LatencyMs());
        assertEquals(1.0d, healthy.availabilityRatio(), 0.0001);

        evaluator.record("gpt-4o-mini", 950L, false, new BigDecimal("1.50"));
        evaluator.record("gpt-4o-mini", 1100L, false, new BigDecimal("1.50"));
        ModelRouteSloEvaluation breached = evaluator.evaluate("gpt-4o-mini");
        assertFalse(breached.sloMet());
        assertEquals(950L, breached.p95LatencyMs());
        assertEquals(20.0d / 22.0d, breached.availabilityRatio(), 0.0001);
        assertTrue(breached.breachReasons().stream().anyMatch(r -> r.contains("p95LatencyMs")));
        assertTrue(breached.breachReasons().stream().anyMatch(r -> r.contains("availability")));
        assertTrue(breached.breachReasons().stream().anyMatch(r -> r.contains("avgCostPerCallUsd")));

        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluate(null));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluate("  "));
    }

    @Test
    void logbackSpringXmlRedactsMessagesAndExceptionsWhilePreservingTraceIds() throws Exception {
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream origOut = System.out;
        LoggerContext context = new LoggerContext();
        LogbackMDCAdapter mdcAdapter = new LogbackMDCAdapter();
        context.setMDCAdapter(mdcAdapter);

        try {
            System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            try (InputStream xml = getClass().getClassLoader().getResourceAsStream("logback-spring.xml")) {
                configurator.doConfigure(xml);
            }

            Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
            Appender<ILoggingEvent> consoleAppender = root.getAppender("CONSOLE");
            assertTrue(consoleAppender instanceof ConsoleAppender<?>);
            assertTrue(((ConsoleAppender<?>) consoleAppender).getEncoder() instanceof LayoutWrappingEncoder<?>);

            Logger logger = context.getLogger("com.xbank.opf.runtime.AuditTest");
            mdcAdapter.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
            mdcAdapter.put("spanId", "00f067aa0ba902b7");
            String syntheticBearer = "eyJhbGciOiJSUzI1NiJ9" + ".placeholder.sig";
            String syntheticPassword = "SyntheticPassValue987";

            logger.error(
                    "Dispatched payment iban=AE070331234567890123456 eid=784-1988-1234567-1 Authorization: Bearer "
                            + syntheticBearer + " password=" + syntheticPassword,
                    new IllegalStateException("Failure near iban=AE070331234567890123456 Bearer abc+def/123=")
            );
        } finally {
            mdcAdapter.clear();
            context.stop();
            System.setOut(origOut);
        }

        String logged = captured.toString(StandardCharsets.UTF_8);
        assertTrue(logged.contains("trace=4bf92f3577b34da6a3ce929d0e0e4736"));
        assertTrue(logged.contains("span=00f067aa0ba902b7"));
        assertFalse(logged.contains("AE070331234567890123456"));
        assertFalse(logged.contains("784-1988-1234567-1"));
        assertFalse(logged.contains("eyJhbGciOiJSUzI1NiJ9"));
        assertFalse(logged.contains("SyntheticPassValue987"));
        assertFalse(logged.contains("abc+def/123="));
        assertTrue(logged.contains("[REDACTED_IBAN]"));
        assertTrue(logged.contains("[REDACTED_EID]"));
        assertTrue(logged.contains("[REDACTED_SECRET]"));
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
