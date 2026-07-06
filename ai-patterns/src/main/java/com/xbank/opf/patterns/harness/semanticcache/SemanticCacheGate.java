package com.xbank.opf.patterns.harness.semanticcache;

import com.xbank.opf.patterns.harness.AiMessage;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

@Service
public class SemanticCacheGate {

    private final SemanticCachePolicy policy;
    private final EmbeddingGeneratorPort embeddingGenerator;
    private final SemanticCacheStorePort cacheStore;
    private final SemanticCacheTelemetryPort telemetry;
    private final Clock clock;
    private final boolean enabled;

    public SemanticCacheGate(
            SemanticCachePolicy policy,
            EmbeddingGeneratorPort embeddingGenerator,
            SemanticCacheStorePort cacheStore,
            SemanticCacheTelemetryPort telemetry
    ) {
        this(policy, embeddingGenerator, cacheStore, telemetry, Clock.systemUTC(), true);
    }

    public SemanticCacheGate(
            SemanticCachePolicy policy,
            EmbeddingGeneratorPort embeddingGenerator,
            SemanticCacheStorePort cacheStore,
            SemanticCacheTelemetryPort telemetry,
            Clock clock,
            boolean enabled
    ) {
        this.policy = policy;
        this.embeddingGenerator = embeddingGenerator;
        this.cacheStore = cacheStore;
        this.telemetry = telemetry;
        this.clock = clock;
        this.enabled = enabled;
    }

    public static SemanticCacheGate disabled() {
        return new SemanticCacheGate(
                new SemanticCachePolicy(),
                new DeterministicEmbeddingGenerator(),
                new InMemorySemanticCacheStore(),
                new InMemorySemanticCacheTelemetry(),
                Clock.systemUTC(),
                false
        );
    }

    public SemanticCacheDecision lookup(String sessionId, String systemPrompt, String sanitizedPrompt) {
        if (!enabled) {
            return recordWithoutResponse(SemanticCacheDecisionStatus.BYPASSED, null, "semantic cache disabled", 0.0, "");
        }

        SemanticCacheAdmission admission = policy.evaluate(sessionId, systemPrompt, sanitizedPrompt);
        if (!admission.cacheable()) {
            SemanticCacheDecisionStatus status = admission.privacyScope() == PrivacyScope.CACHE_PROHIBITED
                    ? SemanticCacheDecisionStatus.PRIVACY_BLOCKED
                    : SemanticCacheDecisionStatus.BYPASSED;
            return recordWithoutResponse(status, admission, admission.reason(), 0.0, "");
        }

        double[] embedding = embeddingGenerator.embed(admission.key().normalizedIntent());
        Optional<SemanticCacheMatch> match = cacheStore.findNearest(admission.key(), embedding);
        if (match.isEmpty()) {
            return recordWithoutResponse(SemanticCacheDecisionStatus.MISS, admission, "semantic cache miss", 0.0, admission.key().keyHash());
        }

        SemanticCacheMatch candidate = match.get();
        if (candidate.similarity() < admission.minimumSimilarity()) {
            return recordWithoutResponse(
                    SemanticCacheDecisionStatus.MISS,
                    admission,
                    "semantic similarity below threshold",
                    candidate.similarity(),
                    admission.key().keyHash()
            );
        }
        if (!candidate.entry().expiresAt().isAfter(now())) {
            return recordWithoutResponse(
                    SemanticCacheDecisionStatus.STALE,
                    admission,
                    "semantic cache entry failed freshness check",
                    candidate.similarity(),
                    admission.key().keyHash()
            );
        }

        AiMessage response = new AiMessage(candidate.entry().role(), candidate.entry().content());
        record(SemanticCacheDecisionStatus.HIT, admission, "deterministic semantic reuse", candidate.similarity(), admission.key().keyHash());
        return SemanticCacheDecision.hit(response, "deterministic semantic reuse", candidate.similarity(), admission.key().keyHash());
    }

    public void storeApprovedResponse(String sessionId, String systemPrompt, String sanitizedPrompt, AiMessage response) {
        if (!enabled) {
            record(SemanticCacheDecisionStatus.BYPASSED, null, "semantic cache disabled", 0.0, "");
            return;
        }
        if (!canStore(response)) {
            record(SemanticCacheDecisionStatus.WRITE_REJECTED, null, "response is not approved for deterministic reuse", 0.0, "");
            return;
        }

        SemanticCacheAdmission admission = policy.evaluate(sessionId, systemPrompt, sanitizedPrompt);
        if (!admission.cacheable()) {
            record(SemanticCacheDecisionStatus.WRITE_REJECTED, admission, admission.reason(), 0.0, "");
            return;
        }

        double[] embedding = embeddingGenerator.embed(admission.key().normalizedIntent());
        Instant createdAt = now();
        cacheStore.save(new SemanticCacheEntry(
                admission.key(),
                response.getRole(),
                response.getContent(),
                embedding,
                createdAt,
                createdAt.plus(admission.ttl()),
                admission.key().keyHash()
        ));
        record(SemanticCacheDecisionStatus.STORED, admission, "approved response stored for deterministic semantic reuse", 1.0, admission.key().keyHash());
    }

    private boolean canStore(AiMessage response) {
        if (response == null || response.getContent() == null || response.getContent().isBlank()) {
            return false;
        }
        String content = response.getContent();
        return !content.startsWith("DETERMINISTIC_FALLBACK:")
                && !content.startsWith("SYSTEM_ALERT:");
    }

    private SemanticCacheDecision recordWithoutResponse(
            SemanticCacheDecisionStatus status,
            SemanticCacheAdmission admission,
            String reason,
            double similarity,
            String keyHash
    ) {
        record(status, admission, reason, similarity, keyHash);
        return SemanticCacheDecision.withoutResponse(status, reason, similarity, keyHash);
    }

    private void record(SemanticCacheDecisionStatus status, SemanticCacheAdmission admission, String reason, double similarity, String keyHash) {
        telemetry.record(new SemanticCacheTelemetryEvent(
                status,
                admission != null && admission.key() != null ? admission.key().route() : SemanticCachePolicy.ROUTE,
                admission != null ? admission.privacyScope() : PrivacyScope.CACHE_PROHIBITED,
                reason,
                similarity,
                keyHash,
                now()
        ));
    }

    private Instant now() {
        return Instant.now(clock);
    }
}
