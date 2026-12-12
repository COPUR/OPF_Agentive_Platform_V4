package com.xbank.opf.patterns.harness.sandwich;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.xbank.opf.patterns.harness.StructuredOpenFinanceSanitizer;
import com.xbank.opf.patterns.harness.StructuredOpenFinanceSanitizer.SanitizationResult;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCachePolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Applies schema validation, PII tokenization, prompt-injection checks, and
 * {@link ProbabilisticToDeterministicSandwich} admission before executing any MCP tool.
 */
@Service
public class McpToolExecutionAdmissionGate {

    private final ProbabilisticToDeterministicSandwich sandwich;
    private final StructuredOpenFinanceSanitizer sanitizer;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public McpToolExecutionAdmissionGate(
            ProbabilisticToDeterministicSandwich sandwich,
            StructuredOpenFinanceSanitizer sanitizer,
            Clock clock
    ) {
        this(sandwich, sanitizer, clock, new ObjectMapper());
    }

    @Autowired
    public McpToolExecutionAdmissionGate(
            ProbabilisticToDeterministicSandwich sandwich,
            StructuredOpenFinanceSanitizer sanitizer
    ) {
        this(sandwich, sanitizer, Clock.systemUTC(), new ObjectMapper());
    }

    McpToolExecutionAdmissionGate(
            ProbabilisticToDeterministicSandwich sandwich,
            StructuredOpenFinanceSanitizer sanitizer,
            Clock clock,
            ObjectMapper objectMapper
    ) {
        this.sandwich = Objects.requireNonNull(sandwich, "sandwich is required");
        this.sanitizer = Objects.requireNonNull(sanitizer, "sanitizer is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper is required");
    }

    public McpToolAdmissionOutcome evaluateAndExecute(
            McpToolExecutionRequest request,
            Function<String, String> executor
    ) {
        Objects.requireNonNull(request, "request is required");
        Objects.requireNonNull(executor, "executor is required");

        Instant now = clock.instant();
        String rawArgs = request.argumentsJson();
        boolean schemaValid = isValidSchema(rawArgs, request.requiredFields());
        boolean policySafe = !SemanticCachePolicy.containsPromptInjection(rawArgs);

        SanitizationResult sanitized = sanitizer.sanitize(rawArgs, request.vault());
        String tokenizedArgs = sanitized.sanitizedPayload() == null ? "" : sanitized.sanitizedPayload();
        boolean piiSafe = !SemanticCachePolicy.containsRawPii(tokenizedArgs);
        boolean provenanceTrusted = request.memoryTrusted()
                && request.provenanceSource() != null
                && !request.provenanceSource().isBlank();

        DeterministicSandwichDecision decision = sandwich.decide(new ProbabilisticSignal(
                request.toolName(),
                request.confidence(),
                schemaValid,
                policySafe,
                piiSafe,
                provenanceTrusted,
                request.sideEffecting()
        ));

        if (decision.status() == SandwichDecisionStatus.ACCEPTED) {
            String reconstructed = sanitizer.reconstructForApprovedDownstream(
                    tokenizedArgs,
                    request.vault(),
                    true
            );
            String output = executor.apply(reconstructed);
            return new McpToolAdmissionOutcome(
                    decision,
                    true,
                    tokenizedArgs,
                    Optional.ofNullable(output),
                    request.traceId(),
                    now.getEpochSecond(),
                    now.toEpochMilli(),
                    now
            );
        }

        return new McpToolAdmissionOutcome(
                decision,
                false,
                tokenizedArgs,
                Optional.empty(),
                request.traceId(),
                now.getEpochSecond(),
                now.toEpochMilli(),
                now
        );
    }

    private boolean isValidSchema(String argumentsJson, java.util.List<String> requiredFields) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(argumentsJson);
            if (root == null || !root.isObject()) {
                return false;
            }
            for (String field : requiredFields) {
                JsonNode node = root.get(field);
                if (node == null || node.isNull()) {
                    return false;
                }
                if (node.isString() && node.asString().isBlank()) {
                    return false;
                }
            }
            return true;
        } catch (JacksonException ex) {
            return false;
        }
    }
}
