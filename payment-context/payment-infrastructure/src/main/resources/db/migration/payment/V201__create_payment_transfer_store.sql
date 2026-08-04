CREATE SCHEMA IF NOT EXISTS payment_processing;

CREATE TABLE IF NOT EXISTS payment_processing.payment_transfers (
    payment_id VARCHAR(160) PRIMARY KEY,
    customer_id VARCHAR(160) NOT NULL,
    from_account_id VARCHAR(160),
    to_account_id VARCHAR(160),
    amount NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    fee NUMERIC(19, 2) NOT NULL CHECK (fee >= 0),
    currency CHAR(3) NOT NULL,
    payment_type VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    description VARCHAR(500),
    failure_reason VARCHAR(1000),
    created_at TIMESTAMP NOT NULL,
    completed_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_payment_transfer_customer_created
    ON payment_processing.payment_transfers (customer_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_transfer_status_created
    ON payment_processing.payment_transfers (status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_transfer_from_created
    ON payment_processing.payment_transfers (from_account_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_transfer_to_created
    ON payment_processing.payment_transfers (to_account_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_transfer_amount
    ON payment_processing.payment_transfers (amount);
