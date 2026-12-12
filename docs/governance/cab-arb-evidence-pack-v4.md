# OPF-14 (OPF4-T08): OpenTelemetry Tracing, Model-Route SLOs, Log Redaction & CAB/ARB Pack

## Changes
- **W3C Trace Context & OpenTelemetry Spans (`W3cTraceContext`, `OtelSpanRecord`, `OtelSpanTelemetryRecorder`):**
  - Strictly validates and propagates W3C `traceparent` headers (`00-<traceId>-<spanId>-<flags>`), derives child spans preserving `traceId`, and records model-route telemetry spans with PII/token redaction.
- **Model-Route SLO Evaluation (`ModelRouteSloPolicy`, `ModelRouteSloEvaluation`, `ModelRouteSloEvaluator`):**
  - Tracks per-route latency, availability ratio, and average cost per call against SLO thresholds (`p95LatencyMs`, `minAvailabilityRatio`, `maxAvgCostPerCallUsd`).
- **Runtime Logback Redaction (`RedactingMessageConverter`, `ai-patterns/src/main/resources/logback-spring.xml`):**
  - Enforces runtime Logback message redaction of UAE IBANs, Emirates IDs, Bearer tokens, and API secrets while retaining OTel `traceId`/`spanId` MDC fields.
- **CAB / ARB Evidence Pack Automation (`scripts/generate_cab_arb_pack.py`, `scripts/test_generate_cab_arb_pack.py`):**
  - Deterministically compiles and verifies mandatory governance artifacts and ADRs into SHA-256 checksummed JSON and Markdown packs in CI (`>= 85%` Python script coverage).
