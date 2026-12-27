CREATE TABLE IF NOT EXISTS mediator_payment_commands (
    command_id      VARCHAR(128)   PRIMARY KEY,
    idempotency_key VARCHAR(128)   NOT NULL UNIQUE,
    source_account  VARCHAR(64)    NOT NULL,
    target_account  VARCHAR(64)    NOT NULL,
    amount          NUMERIC(19, 4) NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    trace_id        VARCHAR(128)   NOT NULL,
    epoch           BIGINT         NOT NULL,
    status          VARCHAR(32)    NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL,
    updated_at      TIMESTAMPTZ    NOT NULL,
    version         BIGINT         NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS mediator_outbox_events (
    event_id        VARCHAR(128)   PRIMARY KEY,
    aggregate_id    VARCHAR(128)   NOT NULL,
    event_type      VARCHAR(128)   NOT NULL,
    idempotency_key VARCHAR(128)   NOT NULL,
    payload         TEXT           NOT NULL,
    trace_id        VARCHAR(128)   NOT NULL,
    epoch           BIGINT         NOT NULL,
    status          VARCHAR(32)    NOT NULL,
    retry_count     INTEGER        NOT NULL,
    max_retries     INTEGER        NOT NULL,
    last_error      VARCHAR(1024),
    created_at      TIMESTAMPTZ    NOT NULL,
    published_at    TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_mediator_outbox_dispatchable
    ON mediator_outbox_events (status, created_at, event_id);
