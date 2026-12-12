CREATE SCHEMA IF NOT EXISTS loan_service;

CREATE TABLE IF NOT EXISTS loan_service.loans (
    loan_id VARCHAR(160) PRIMARY KEY,
    customer_id VARCHAR(160) NOT NULL,
    principal_amount NUMERIC(19, 2) NOT NULL CHECK (principal_amount > 0),
    currency CHAR(3) NOT NULL,
    annual_interest_rate NUMERIC(9, 4) NOT NULL CHECK (annual_interest_rate >= 0),
    term_months INTEGER NOT NULL CHECK (term_months > 0),
    status VARCHAR(50) NOT NULL,
    application_date DATE NOT NULL,
    approval_date DATE,
    disbursement_date DATE,
    maturity_date DATE,
    outstanding_balance NUMERIC(19, 2) NOT NULL CHECK (outstanding_balance >= 0),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_loans_customer_id
    ON loan_service.loans (customer_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_loans_status
    ON loan_service.loans (status, updated_at DESC);

CREATE TABLE IF NOT EXISTS loan_service.loan_installments (
    loan_id VARCHAR(160) NOT NULL REFERENCES loan_service.loans (loan_id) ON DELETE CASCADE,
    installment_number INTEGER NOT NULL,
    customer_id VARCHAR(160) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL,
    due_date DATE NOT NULL,
    paid_amount NUMERIC(19, 2) NOT NULL DEFAULT 0,
    paid_date TIMESTAMP,
    status VARCHAR(40) NOT NULL,
    PRIMARY KEY (loan_id, installment_number)
);

CREATE TABLE IF NOT EXISTS loan_service.event_outbox (
    id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    aggregate_type VARCHAR(80) NOT NULL,
    aggregate_id VARCHAR(160) NOT NULL,
    event_type VARCHAR(160) NOT NULL,
    topic_name VARCHAR(240) NOT NULL,
    payload JSONB NOT NULL,
    correlation_id VARCHAR(128),
    traceparent VARCHAR(128),
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    retry_count INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    dead_lettered_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_loan_outbox_created_at
    ON loan_service.event_outbox (created_at ASC)
    WHERE dead_lettered_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_loan_outbox_aggregate
    ON loan_service.event_outbox (aggregate_id, occurred_at);

CREATE TABLE IF NOT EXISTS loan_service.outbox_dispatches (
    event_id UUID PRIMARY KEY,
    topic_name VARCHAR(240) NOT NULL,
    dispatched_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_loan_outbox_dispatches_at
    ON loan_service.outbox_dispatches (dispatched_at);
