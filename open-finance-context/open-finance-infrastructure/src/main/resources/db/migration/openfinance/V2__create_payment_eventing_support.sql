CREATE TABLE open_finance.payment_transaction (
    payment_id VARCHAR(80) PRIMARY KEY,
    consent_id VARCHAR(120) NOT NULL,
    tpp_id VARCHAR(120) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    status VARCHAR(64) NOT NULL,
    debtor_account_id VARCHAR(160) NOT NULL,
    creditor_account_identification VARCHAR(160) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL,
    requested_execution_date DATE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    UNIQUE (tpp_id, idempotency_key)
);

CREATE INDEX idx_payment_transaction_consent
    ON open_finance.payment_transaction (consent_id, created_at DESC);

CREATE TABLE open_finance.payment_idempotency (
    idempotency_key VARCHAR(160) NOT NULL,
    tpp_id VARCHAR(120) NOT NULL,
    request_hash VARCHAR(128) NOT NULL,
    payment_id VARCHAR(80) NOT NULL,
    consent_id VARCHAR(120) NOT NULL,
    payment_status VARCHAR(64) NOT NULL,
    interaction_id VARCHAR(160) NOT NULL,
    payment_created_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (idempotency_key, tpp_id),
    FOREIGN KEY (payment_id) REFERENCES open_finance.payment_transaction(payment_id),
    CHECK (expires_at > created_at)
);

CREATE INDEX idx_payment_idempotency_expiry
    ON open_finance.payment_idempotency (expires_at);

CREATE TABLE open_finance.event_inbox (
    event_id UUID NOT NULL,
    consumer_group VARCHAR(160) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (event_id, consumer_group)
);

CREATE INDEX idx_event_inbox_retention
    ON open_finance.event_inbox (received_at);
