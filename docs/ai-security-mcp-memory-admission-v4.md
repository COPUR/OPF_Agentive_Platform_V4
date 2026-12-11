# OPF-8 (OPF4-T03): Deterministic Sandwich Gate for MCP Execution, Schema Validation, and Memory-Write Admission

## Overview
Extends `ProbabilisticToDeterministicSandwich` (`com.xbank.opf.patterns.harness.sandwich`) to enforce fail-closed deterministic admission across MCP tool execution and persistent memory writes:

1. **MCP Tool Execution Admission (`McpToolExecutionAdmissionGate`)**:
   - Parses `argumentsJson` and validates all declared `requiredFields` against JSON object constraints before execution (`SCHEMA_INVALID` routes to `HITL_REQUIRED`).
   - Screens raw arguments against `SemanticCachePolicy.containsPromptInjection(...)` (`AI_SECURITY_POLICY_FAILED`).
   - Tokenizes Open Finance PII via `StructuredOpenFinanceSanitizer` + `PiiTokenVault` (`tokenizedArguments`) and validates residual PII safety.
   - Verifies memory trust and non-blank `provenanceSource` (`MEMORY_TRUST_FAILED`).
   - Reconstructs tokenized parameters (`vault.reconstruct(..., true)`) **only** when `ProbabilisticToDeterministicSandwich.decide(...)` returns `ACCEPTED`, recording `traceId`, `epochSeconds`, `epochMillis`, and `occurredAt`.

2. **Memory-Write Admission (`MemoryWriteAdmissionGate`)**:
   - Computes trust score from `freezeActive`, `provenanceVerified`, `source`, prompt-injection check, and raw PII safety.
   - Admits sanitized payloads (`SafeContent`) to `MemoryBank` only when `ACCEPTED`.
   - Emits a redacted `ForensicSnapshot` (`sha256Digest`, `reason`, `trustScore`, `occurredAt`) without storing raw PII on rejection/freeze.
