CREATE SCHEMA IF NOT EXISTS open_finance;

CREATE TABLE open_finance.event_outbox (
    id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    aggregate_type VARCHAR(120) NOT NULL,
    aggregate_id VARCHAR(160) NOT NULL,
    event_type VARCHAR(160) NOT NULL,
    contract_name VARCHAR(200) NOT NULL,
    contract_version VARCHAR(32) NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    tenant_id VARCHAR(120) NOT NULL,
    correlation_id VARCHAR(160) NOT NULL,
    causation_id VARCHAR(160),
    traceparent VARCHAR(160),
    data_classification VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX idx_event_outbox_aggregate_order
    ON open_finance.event_outbox (aggregate_id, occurred_at, id);

CREATE INDEX idx_event_outbox_retention
    ON open_finance.event_outbox (created_at);

COMMENT ON TABLE open_finance.event_outbox IS
    'Append-only transactional outbox captured by Debezium; never update publication state.';

COMMENT ON COLUMN open_finance.event_outbox.idempotency_key IS
    'Stable event UUID used by publishers and consumers to deduplicate retries.';
