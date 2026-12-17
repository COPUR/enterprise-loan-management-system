-- LN-07: Durable atomic idempotency table and checkout loan metadata columns
ALTER TABLE loan_service.loans
    ADD COLUMN IF NOT EXISTS checkout_merchant_id VARCHAR(120),
    ADD COLUMN IF NOT EXISTS checkout_order_id VARCHAR(120),
    ADD COLUMN IF NOT EXISTS checkout_lender_id VARCHAR(120),
    ADD COLUMN IF NOT EXISTS credit_reserved BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS loan_service.checkout_loan_idempotency (
    scoped_key VARCHAR(255) PRIMARY KEY,
    fingerprint VARCHAR(512) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    response_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_checkout_idempotency_expires_at
    ON loan_service.checkout_loan_idempotency (expires_at);
