CREATE SCHEMA IF NOT EXISTS amanahfi_payments;

CREATE TABLE IF NOT EXISTS amanahfi_payments.payments (
    payment_id VARCHAR(160) PRIMARY KEY,
    from_account_id VARCHAR(160) NOT NULL,
    to_account_id VARCHAR(160) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL,
    currency CHAR(3) NOT NULL,
    payment_type VARCHAR(50) NOT NULL,
    reference VARCHAR(255) NOT NULL,
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    processed_at TIMESTAMP,
    completed_at TIMESTAMP,
    failed_at TIMESTAMP,
    processing_reference VARCHAR(255),
    settlement_reference VARCHAR(255),
    failure_reason VARCHAR(1000),
    islamic_compliant BOOLEAN NOT NULL DEFAULT FALSE,
    cbdc_payment BOOLEAN NOT NULL DEFAULT FALSE,
    stablecoin_payment BOOLEAN NOT NULL DEFAULT FALSE,
    stablecoin_type VARCHAR(50),
    requires_currency_conversion BOOLEAN NOT NULL DEFAULT FALSE,
    source_currency CHAR(3),
    target_currency CHAR(3),
    compliance_checked BOOLEAN NOT NULL DEFAULT FALSE,
    compliance_check_reference VARCHAR(255),
    compliance_notes VARCHAR(1000),
    settlement_time_seconds BIGINT
);

CREATE TABLE IF NOT EXISTS amanahfi_payments.payment_fees (
    fee_id VARCHAR(160) PRIMARY KEY,
    payment_id VARCHAR(160) NOT NULL REFERENCES amanahfi_payments.payments(payment_id) ON DELETE CASCADE,
    fee_type VARCHAR(50) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL,
    currency CHAR(3) NOT NULL,
    description VARCHAR(500) NOT NULL,
    applied_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_amanahfi_payment_status_created
    ON amanahfi_payments.payments (status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_amanahfi_payment_from_created
    ON amanahfi_payments.payments (from_account_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_amanahfi_payment_to_created
    ON amanahfi_payments.payments (to_account_id, created_at DESC);
