#!/bin/bash
# init-embeddings.sh
# Initializes the pgvector semantic cache schema for the sandbox.

export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"

echo "Waiting for postgres-vector to be ready..."
sleep 10

echo "Initializing pgvector and semantic cache tables..."

export PGPASSWORD="${PGPASSWORD:-${POSTGRES_PASSWORD:?set PGPASSWORD or POSTGRES_PASSWORD}}"

# Get the postgres pod name
PG_POD=$(oc get pod -n opf-sandbox -l app=postgres-vector -o jsonpath="{.items[0].metadata.name}")

# Create Extension and Table
oc exec -n opf-sandbox -it $PG_POD -- psql -U opfuser -d semantic_cache -c "CREATE EXTENSION IF NOT EXISTS vector;"
oc exec -n opf-sandbox -it $PG_POD -- psql -U opfuser -d semantic_cache -c "
CREATE TABLE IF NOT EXISTS semantic_cache_entries (
    key_hash VARCHAR(64) PRIMARY KEY,
    route VARCHAR(80) NOT NULL,
    privacy_scope VARCHAR(40) NOT NULL,
    privacy_partition VARCHAR(120) NOT NULL,
    normalized_intent TEXT NOT NULL,
    role VARCHAR(40) NOT NULL,
    content TEXT NOT NULL,
    embedding vector(64),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    trace_id VARCHAR(128) NOT NULL
);
CREATE INDEX IF NOT EXISTS semantic_cache_scope_idx
    ON semantic_cache_entries (route, privacy_scope, privacy_partition, expires_at);
"

echo "Vector semantic cache initialized successfully!"
