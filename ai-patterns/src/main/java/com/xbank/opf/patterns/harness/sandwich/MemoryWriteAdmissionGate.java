package com.xbank.opf.patterns.harness.sandwich;

import com.xbank.opf.patterns.harness.AiMessage;
import com.xbank.opf.patterns.harness.MemoryBank;
import com.xbank.opf.patterns.harness.StructuredOpenFinanceSanitizer;
import com.xbank.opf.patterns.harness.StructuredOpenFinanceSanitizer.SanitizationResult;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCachePolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Evaluates trust, provenance, freeze state, sanitization, and policy safety via
 * {@link ProbabilisticToDeterministicSandwich} before persisting to {@link MemoryBank}.
 */
@Service
public class MemoryWriteAdmissionGate {

    private final ProbabilisticToDeterministicSandwich sandwich;
    private final StructuredOpenFinanceSanitizer sanitizer;
    private final Clock clock;

    public MemoryWriteAdmissionGate(
            ProbabilisticToDeterministicSandwich sandwich,
            StructuredOpenFinanceSanitizer sanitizer,
            Clock clock
    ) {
        this.sandwich = Objects.requireNonNull(sandwich, "sandwich is required");
        this.sanitizer = Objects.requireNonNull(sanitizer, "sanitizer is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Autowired
    public MemoryWriteAdmissionGate(
            ProbabilisticToDeterministicSandwich sandwich,
            StructuredOpenFinanceSanitizer sanitizer
    ) {
        this(sandwich, sanitizer, Clock.systemUTC());
    }

    public MemoryAdmissionOutcome admit(MemoryWriteRequest request, MemoryBank memoryBank) {
        Objects.requireNonNull(request, "request is required");
        Objects.requireNonNull(memoryBank, "memoryBank is required");

        Instant now = clock.instant();
        String rawContent = request.rawContent() == null ? "" : request.rawContent();
        boolean policySafe = !SemanticCachePolicy.containsPromptInjection(rawContent)
                && !request.freezeActive();
        SanitizationResult sanitized = sanitizer.sanitize(rawContent, request.vault());
        String safeContent = sanitized.sanitizedPayload() == null ? "" : sanitized.sanitizedPayload();
        boolean piiSafe = !SemanticCachePolicy.containsRawPii(safeContent);

        double trustScore = computeTrustScore(request, policySafe, piiSafe);
        boolean memoryTrusted = trustScore >= 0.70 && !request.freezeActive() && request.provenanceVerified();

        DeterministicSandwichDecision decision = sandwich.decide(new ProbabilisticSignal(
                "memory-write:" + (request.source() == null ? "unknown" : request.source()),
                request.confidence(),
                request.schemaValid() && !rawContent.isBlank(),
                policySafe,
                piiSafe,
                memoryTrusted,
                true
        ));

        if (decision.status() == SandwichDecisionStatus.ACCEPTED) {
            memoryBank.saveMessage(request.sessionId(), new AiMessage(request.role(), safeContent));
            return new MemoryAdmissionOutcome(
                    decision,
                    true,
                    safeContent,
                    trustScore,
                    Optional.empty(),
                    request.traceId(),
                    now.getEpochSecond(),
                    now.toEpochMilli(),
                    now
            );
        }

        ForensicSnapshot snapshot = new ForensicSnapshot(
                request.sessionId(),
                request.traceId(),
                sha256Hex(rawContent),
                decision.reason(),
                trustScore,
                now
        );
        return new MemoryAdmissionOutcome(
                decision,
                false,
                safeContent,
                trustScore,
                Optional.of(snapshot),
                request.traceId(),
                now.getEpochSecond(),
                now.toEpochMilli(),
                now
        );
    }

    private static double computeTrustScore(MemoryWriteRequest request, boolean policySafe, boolean piiSafe) {
        if (request.freezeActive() || !policySafe || !piiSafe) {
            return 0.0;
        }
        if (!request.provenanceVerified() || request.source() == null || request.source().isBlank()) {
            return 0.25;
        }
        return request.confidence();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
