CREATE SCHEMA IF NOT EXISTS customer_service;

CREATE TABLE IF NOT EXISTS customer_service.customers (
    id BIGSERIAL PRIMARY KEY,
    customer_id VARCHAR(160),
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    email VARCHAR(255) NOT NULL UNIQUE,
    phone_number VARCHAR(50),
    credit_limit NUMERIC(19, 2),
    used_credit NUMERIC(19, 2) DEFAULT 0,
    currency CHAR(3) NOT NULL,
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT DEFAULT 0,
    phone VARCHAR(50),
    date_of_birth DATE,
    monthly_income NUMERIC(19, 2)
);

ALTER TABLE customer_service.customers
    ADD COLUMN IF NOT EXISTS customer_id VARCHAR(160),
    ADD COLUMN IF NOT EXISTS phone_number VARCHAR(50),
    ADD COLUMN IF NOT EXISTS credit_limit NUMERIC(19, 2),
    ADD COLUMN IF NOT EXISTS used_credit NUMERIC(19, 2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;

ALTER TABLE customer_service.customers
    ALTER COLUMN phone DROP NOT NULL,
    ALTER COLUMN date_of_birth DROP NOT NULL,
    ALTER COLUMN monthly_income DROP NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_customer_customer_id
    ON customer_service.customers (customer_id);

CREATE TABLE IF NOT EXISTS customer_service.event_outbox (
    id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    aggregate_type VARCHAR(80) NOT NULL,
    aggregate_id VARCHAR(160) NOT NULL,
    event_type VARCHAR(160) NOT NULL,
    contract_name VARCHAR(200) NOT NULL,
    contract_version VARCHAR(32) NOT NULL,
    topic_name VARCHAR(240) NOT NULL,
    payload JSONB NOT NULL,
    correlation_id VARCHAR(160) NOT NULL,
    tenant_id VARCHAR(120) NOT NULL,
    causation_id VARCHAR(160),
    traceparent VARCHAR(160),
    data_classification VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_customer_outbox_aggregate
    ON customer_service.event_outbox (aggregate_id, occurred_at);
CREATE INDEX IF NOT EXISTS idx_customer_outbox_created
    ON customer_service.event_outbox (created_at);

CREATE TABLE IF NOT EXISTS customer_service.event_inbox (
    event_id UUID NOT NULL,
    consumer_group VARCHAR(160) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (event_id, consumer_group)
);

CREATE INDEX IF NOT EXISTS idx_customer_inbox_received
    ON customer_service.event_inbox (received_at);
