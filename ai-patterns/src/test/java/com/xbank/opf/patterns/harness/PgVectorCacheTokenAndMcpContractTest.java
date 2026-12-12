package com.xbank.opf.patterns.harness;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.FteOnboardingService;
import com.xbank.opf.patterns.fte.config.FteProperties;
import com.xbank.opf.patterns.fte.economics.FteCostOptimizer;
import com.xbank.opf.patterns.fte.economics.FteEconomicsProfile;
import com.xbank.opf.patterns.harness.sandwich.ProbabilisticToDeterministicSandwich;
import com.xbank.opf.patterns.harness.semanticcache.DeterministicEmbeddingGenerator;
import com.xbank.opf.patterns.harness.semanticcache.InMemorySemanticCacheTelemetry;
import com.xbank.opf.patterns.harness.semanticcache.PgVectorSemanticCacheStore;
import com.xbank.opf.patterns.harness.semanticcache.PrivacyScope;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheEntry;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheGate;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheKey;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheMatch;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCachePolicy;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PgVectorCacheTokenAndMcpContractTest {

    @Test
    void pgVectorStorePersistsUpsertAndQueriesPartitionScopedCosineSimilarity() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement upsertStmt = mock(PreparedStatement.class);
        PreparedStatement queryStmt = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("INSERT INTO semantic_cache_entries"))).thenReturn(upsertStmt);
        when(connection.prepareStatement(contains("<=> CAST(? AS vector)"))).thenReturn(queryStmt);
        when(queryStmt.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);

        SemanticCacheKey key = SemanticCacheKey.of(
                "model-agnostic-harness",
                PrivacyScope.SESSION_PRIVATE,
                "sess-pg",
                "summarize open finance controls"
        );
        double[] vector = new DeterministicEmbeddingGenerator().embed(key.normalizedIntent());
        Instant now = Instant.parse("2026-12-12T04:00:00Z");
        SemanticCacheEntry entry = new SemanticCacheEntry(
                key,
                "assistant",
                "Verified HLD control summary",
                vector,
                now,
                now.plusSeconds(600),
                "trace-pg-1"
        );

        when(rs.getString("key_hash")).thenReturn(key.keyHash());
        when(rs.getString("route")).thenReturn(key.route());
        when(rs.getString("privacy_scope")).thenReturn(key.privacyScope().name());
        when(rs.getString("privacy_partition")).thenReturn(key.privacyPartition());
        when(rs.getString("normalized_intent")).thenReturn(key.normalizedIntent());
        when(rs.getString("role")).thenReturn("assistant");
        when(rs.getString("content")).thenReturn("Verified HLD control summary");
        when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(now));
        when(rs.getTimestamp("expires_at")).thenReturn(Timestamp.from(now.plusSeconds(600)));
        when(rs.getString("trace_id")).thenReturn("trace-pg-1");
        when(rs.getString("embedding_text")).thenReturn(null);
        when(rs.getDouble("cosine_similarity")).thenReturn(0.99d);

        PgVectorSemanticCacheStore store = new PgVectorSemanticCacheStore(dataSource, 64);
        Statement ddlStmt = mock(Statement.class);
        when(connection.createStatement()).thenReturn(ddlStmt);
        store.ensureSchema();
        verify(ddlStmt).execute(contains("CREATE EXTENSION IF NOT EXISTS vector"));

        store.save(entry);
        verify(upsertStmt).executeUpdate();

        Optional<SemanticCacheMatch> match = store.findNearest(key, vector);
        assertTrue(match.isPresent());
        assertEquals(0.99d, match.get().similarity(), 0.0001);
        assertEquals("Verified HLD control summary", match.get().entry().content());
        verify(connection).prepareStatement(contains("privacy_partition = ?"));

        when(rs.next()).thenReturn(false);
        assertTrue(store.findNearest(key, vector).isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new PgVectorSemanticCacheStore(dataSource, 0));
        assertThrows(IllegalArgumentException.class, () -> store.findNearest(key, new double[]{1.0, 2.0}));
        double[] nanVec = new double[64];
        nanVec[0] = Double.NaN;
        assertThrows(IllegalArgumentException.class, () -> store.findNearest(key, nanVec));
        verify(connection, org.mockito.Mockito.atLeastOnce()).prepareStatement(anyString());
    }

    @Test
    void handlesSqlExceptionsAndTokenValidationEdgeCases() throws Exception {
        DataSource failingDs = mock(DataSource.class);
        when(failingDs.getConnection()).thenThrow(new java.sql.SQLException("pg unreachable"));
        PgVectorSemanticCacheStore store = new PgVectorSemanticCacheStore(failingDs);
        SemanticCacheKey key = SemanticCacheKey.of(
                "model-agnostic-harness",
                PrivacyScope.ORGANIZATION_SHARED,
                "org",
                "check rules"
        );
        double[] vector = new DeterministicEmbeddingGenerator().embed(key.normalizedIntent());
        Instant now = Instant.parse("2026-12-12T04:00:00Z");
        SemanticCacheEntry entry = new SemanticCacheEntry(key, "assistant", "ok", vector, now, now.plusSeconds(60), "t1");

        assertThrows(IllegalStateException.class, store::ensureSchema);
        assertThrows(IllegalStateException.class, () -> store.save(entry));
        assertThrows(IllegalStateException.class, () -> store.findNearest(key, vector));

        assertThrows(IllegalArgumentException.class, () -> new ModelTokenUsage(-1, 1, 0, "MODEL_RESPONSE"));
        assertThrows(IllegalArgumentException.class, () -> new ModelTokenUsage(1, 2, 4, "MODEL_RESPONSE"));
        assertThrows(IllegalArgumentException.class, () -> new ModelTokenUsage(1, 1, 2, " "));
        assertEquals(0, ModelTokenUsage.zero().add(null).totalTokens());
        assertEquals(0, ModelTokenUsage.countTokens("  "));
        assertThrows(IllegalArgumentException.class, () -> new FteEconomicsProfile(BigDecimal.TEN).recordTokens(-1, 0));
    }

    @Test
    void harnessAndCostOptimizerCaptureRealModelTokensWithoutHardcodedZeros() {
        AiModelClient modelClient = mock(AiModelClient.class);
        MemoryBank memoryBank = mock(MemoryBank.class);
        InMemorySemanticCacheTelemetry telemetry = new InMemorySemanticCacheTelemetry();
        SemanticCacheGate gate = new SemanticCacheGate(
                new SemanticCachePolicy(),
                new DeterministicEmbeddingGenerator(),
                new com.xbank.opf.patterns.harness.semanticcache.InMemorySemanticCacheStore(),
                telemetry,
                Clock.fixed(Instant.parse("2026-12-12T04:00:00Z"), ZoneOffset.UTC),
                true
        );

        ModelAgnosticHarness harness = new ModelAgnosticHarness(
                modelClient,
                memoryBank,
                new AiDataSanitizer(),
                new ProbabilisticToDeterministicSandwich(),
                gate
        );

        when(memoryBank.getHistory("sess-tok")).thenReturn(List.of());
        when(modelClient.executeInference("system", List.of(), "Summarize Open Finance consent quota"))
                .thenReturn(new AiMessage(
                        "assistant",
                        "Quota policy summary",
                        new ModelTokenUsage(128, 64, 192, "MODEL_RESPONSE")
                ));

        String first = harness.executeWithMemory("sess-tok", "system", "Summarize Open Finance consent quota");
        assertEquals("Quota policy summary", first);

        ModelTokenUsage firstUsage = harness.getSessionTokenUsage("sess-tok");
        assertNotNull(firstUsage);
        assertEquals(128, firstUsage.promptTokens());
        assertEquals(64, firstUsage.completionTokens());
        assertEquals(192, firstUsage.totalTokens());
        assertEquals("MODEL_RESPONSE", firstUsage.source());

        String second = harness.executeWithMemory("sess-tok", "system", "Summarize Open Finance consent quota");
        assertEquals("Quota policy summary", second);

        ModelTokenUsage cumulative = harness.getSessionTokenUsage("sess-tok");
        assertEquals(128, cumulative.promptTokens());
        assertEquals(64, cumulative.completionTokens());
        assertEquals(192, cumulative.totalTokens());

        AiMessage localMsg = new LocalAiModelClient().executeInference("sys", List.of(), "Audit FAPI2 consent endpoint");
        assertNotNull(localMsg.getTokenUsage());
        assertTrue(localMsg.getTokenUsage().totalTokens() > 0);

        String roleSession = FteOnboardingService.getSessionIdForRole(AgentFteRole.CODE_AUDIT_TELEMETRY);
        AgentFteData fteData = new AgentFteData();
        fteData.setEconomicsProfile(new FteEconomicsProfile(new BigDecimal("100.00")));
        when(memoryBank.getFteData(roleSession)).thenReturn(fteData);

        FteProperties fteProperties = new FteProperties();
        fteProperties.getEconomics().setCostLow(new BigDecimal("0.05"));
        fteProperties.getEconomics().setCostMedium(new BigDecimal("0.50"));
        fteProperties.getEconomics().setCostHigh(new BigDecimal("2.00"));
        FteCostOptimizer optimizer = new FteCostOptimizer(memoryBank, fteProperties);
        io.temporal.client.WorkflowClient wfClient = mock(io.temporal.client.WorkflowClient.class);
        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(harness, optimizer, fteProperties, memoryBank, wfClient);

        when(memoryBank.getFteData(FteOnboardingService.getSessionIdForRole(AgentFteRole.AUTONOMOUS_INGESTION)))
                .thenReturn(fteData);
        when(modelClient.executeInference(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.eq("Summarize CBUAE consent cap")
        )).thenReturn(new AiMessage("assistant", "Consent cap policy summary", new ModelTokenUsage(100, 40, 140, "MODEL_RESPONSE")));
        when(modelClient.executeInference(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.eq("Generate Temporal disaster recovery Kafka broker failover runbook")
        )).thenReturn(new AiMessage("assistant", "Revocation policy summary", new ModelTokenUsage(50, 20, 70, "MODEL_RESPONSE")));

        String r1 = coordinator.dispatchTask(AgentFteRole.AUTONOMOUS_INGESTION, "Summarize CBUAE consent cap");
        assertEquals("Consent cap policy summary", r1);
        assertEquals(100L, fteData.getEconomicsProfile().getObservedPromptTokens());
        assertEquals(40L, fteData.getEconomicsProfile().getObservedCompletionTokens());

        String r2 = coordinator.dispatchTask(AgentFteRole.AUTONOMOUS_INGESTION, "Summarize CBUAE consent cap");
        assertEquals("Consent cap policy summary", r2);
        assertEquals(100L, fteData.getEconomicsProfile().getObservedPromptTokens());
        assertEquals(40L, fteData.getEconomicsProfile().getObservedCompletionTokens());

        String r3 = coordinator.dispatchTask(AgentFteRole.AUTONOMOUS_INGESTION, "Generate Temporal disaster recovery Kafka broker failover runbook");
        assertEquals("Revocation policy summary", r3);
        assertEquals(150L, fteData.getEconomicsProfile().getObservedPromptTokens());
        assertEquals(60L, fteData.getEconomicsProfile().getObservedCompletionTokens());

        optimizer.recordObservedTokenUsage(AgentFteRole.CODE_AUDIT_TELEMETRY, firstUsage);
        assertEquals(278L, fteData.getEconomicsProfile().getObservedPromptTokens());
        assertEquals(124L, fteData.getEconomicsProfile().getObservedCompletionTokens());
    }
}
