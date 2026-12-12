package com.xbank.opf.patterns.harness.semanticcache;

import com.xbank.opf.patterns.fte.config.AiPatternsModuleProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * JDBC-backed PostgreSQL + pgvector implementation of {@link SemanticCacheStorePort}.
 */
@Repository
@Primary
@ConditionalOnBean(DataSource.class)
public class PgVectorSemanticCacheStore implements SemanticCacheStorePort {

    private static final int DEFAULT_DIMENSIONS = 64;

    private static final String FIND_NEAREST_SQL = """
            SELECT key_hash, route, privacy_scope, privacy_partition, normalized_intent,
                   role, content, embedding::text AS embedding_text, created_at, expires_at, trace_id,
                   1.0 - (embedding <=> CAST(? AS vector)) AS cosine_similarity
            FROM semantic_cache_entries
            WHERE route = ?
              AND privacy_scope = ?
              AND privacy_partition = ?
              AND expires_at > CURRENT_TIMESTAMP
            ORDER BY embedding <=> CAST(? AS vector) ASC
            LIMIT 1
            """;

    private static final String UPSERT_SQL = """
            INSERT INTO semantic_cache_entries (
                key_hash, route, privacy_scope, privacy_partition, normalized_intent,
                role, content, embedding, created_at, expires_at, trace_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS vector), ?, ?, ?)
            ON CONFLICT (key_hash) DO UPDATE SET
                route = EXCLUDED.route,
                privacy_scope = EXCLUDED.privacy_scope,
                privacy_partition = EXCLUDED.privacy_partition,
                normalized_intent = EXCLUDED.normalized_intent,
                role = EXCLUDED.role,
                content = EXCLUDED.content,
                embedding = EXCLUDED.embedding,
                created_at = EXCLUDED.created_at,
                expires_at = EXCLUDED.expires_at,
                trace_id = EXCLUDED.trace_id
            """;

    private final DataSource dataSource;
    private final int dimensions;

    public PgVectorSemanticCacheStore(DataSource dataSource) {
        this(dataSource, DEFAULT_DIMENSIONS);
    }

    @Autowired
    public PgVectorSemanticCacheStore(
            DataSource dataSource,
            AiPatternsModuleProperties properties
    ) {
        this(dataSource, properties.getSemanticCache().getVectorDimensions());
    }

    public PgVectorSemanticCacheStore(
            DataSource dataSource,
            int dimensions
    ) {
        this.dataSource = Objects.requireNonNull(dataSource, "DataSource is required");
        if (dimensions <= 0) {
            throw new IllegalArgumentException("dimensions must be > 0");
        }
        this.dimensions = dimensions;
    }

    public void ensureSchema() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS vector");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS semantic_cache_entries (
                        key_hash VARCHAR(64) PRIMARY KEY,
                        route VARCHAR(80) NOT NULL,
                        privacy_scope VARCHAR(40) NOT NULL,
                        privacy_partition VARCHAR(120) NOT NULL,
                        normalized_intent TEXT NOT NULL,
                        role VARCHAR(40) NOT NULL,
                        content TEXT NOT NULL,
                        embedding vector(%d),
                        created_at TIMESTAMPTZ NOT NULL,
                        expires_at TIMESTAMPTZ NOT NULL,
                        trace_id VARCHAR(128) NOT NULL
                    )
                    """.formatted(dimensions));
            statement.execute("""
                    CREATE INDEX IF NOT EXISTS semantic_cache_scope_idx
                        ON semantic_cache_entries (route, privacy_scope, privacy_partition, expires_at)
                    """);
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to initialize pgvector semantic cache schema", ex);
        }
    }

    @Override
    public Optional<SemanticCacheMatch> findNearest(SemanticCacheKey key, double[] embedding) {
        Objects.requireNonNull(key, "SemanticCacheKey is required");
        String vectorLiteral = toVectorLiteral(embedding);

        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(FIND_NEAREST_SQL)) {
            ps.setString(1, vectorLiteral);
            ps.setString(2, key.route());
            ps.setString(3, key.privacyScope().name());
            ps.setString(4, key.privacyPartition());
            ps.setString(5, vectorLiteral);

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                SemanticCacheKey storedKey = new SemanticCacheKey(
                        rs.getString("route"),
                        PrivacyScope.valueOf(rs.getString("privacy_scope")),
                        rs.getString("privacy_partition"),
                        rs.getString("normalized_intent"),
                        rs.getString("key_hash")
                );
                Instant createdAt = toInstant(rs.getTimestamp("created_at"));
                Instant expiresAt = toInstant(rs.getTimestamp("expires_at"));
                double[] storedEmbedding = parseVectorLiteral(rs.getString("embedding_text"), embedding);
                SemanticCacheEntry entry = new SemanticCacheEntry(
                        storedKey,
                        rs.getString("role"),
                        rs.getString("content"),
                        storedEmbedding,
                        createdAt,
                        expiresAt,
                        rs.getString("trace_id")
                );
                double similarity = clampSimilarity(rs.getDouble("cosine_similarity"));
                return Optional.of(new SemanticCacheMatch(entry, similarity));
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query pgvector semantic cache", ex);
        }
    }

    @Override
    public void save(SemanticCacheEntry entry) {
        Objects.requireNonNull(entry, "SemanticCacheEntry is required");
        String vectorLiteral = toVectorLiteral(entry.embedding());

        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(UPSERT_SQL)) {
            ps.setString(1, entry.key().keyHash());
            ps.setString(2, entry.key().route());
            ps.setString(3, entry.key().privacyScope().name());
            ps.setString(4, entry.key().privacyPartition());
            ps.setString(5, entry.key().normalizedIntent());
            ps.setString(6, entry.role());
            ps.setString(7, entry.content());
            ps.setString(8, vectorLiteral);
            ps.setTimestamp(9, Timestamp.from(entry.createdAt()));
            ps.setTimestamp(10, Timestamp.from(entry.expiresAt()));
            ps.setString(11, entry.traceId());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to persist pgvector semantic cache entry", ex);
        }
    }

    String toVectorLiteral(double[] embedding) {
        if (embedding == null || embedding.length != dimensions) {
            throw new IllegalArgumentException("embedding length must equal configured dimensions (" + dimensions + ")");
        }
        StringJoiner joiner = new StringJoiner(",", "[", "]");
        for (double value : embedding) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("embedding values must be finite numbers");
            }
            joiner.add(Double.toString(value));
        }
        return joiner.toString();
    }

    private static double[] parseVectorLiteral(String literal, double[] fallback) {
        if (literal == null || literal.isBlank()) {
            return Arrays.copyOf(fallback, fallback.length);
        }
        String trimmed = literal.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        String[] parts = trimmed.split(",");
        double[] parsed = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            parsed[i] = Double.parseDouble(parts[i].trim());
        }
        return parsed;
    }

    private static Instant toInstant(Timestamp timestamp) {
        if (timestamp == null) {
            throw new IllegalStateException("Timestamp column in semantic_cache_entries cannot be null");
        }
        return timestamp.toInstant();
    }

    private static double clampSimilarity(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
