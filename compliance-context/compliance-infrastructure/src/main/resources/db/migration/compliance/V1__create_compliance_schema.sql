CREATE TABLE IF NOT EXISTS compliance_results (
    id BIGSERIAL PRIMARY KEY,
    result_id VARCHAR(64) NOT NULL UNIQUE,
    transaction_id VARCHAR(128) NOT NULL UNIQUE,
    customer_id VARCHAR(128) NOT NULL,
    decision VARCHAR(16) NOT NULL,
    checked_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS compliance_result_reasons (
    compliance_result_fk BIGINT NOT NULL REFERENCES compliance_results (id) ON DELETE CASCADE,
    reason VARCHAR(255) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_compliance_results_customer_checked
    ON compliance_results (customer_id, checked_at DESC);
