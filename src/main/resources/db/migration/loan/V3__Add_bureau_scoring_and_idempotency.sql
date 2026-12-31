-- LN-10: Consented KKB/Findeks bureau assessment persistence, audit trail, and durable atomic idempotency
ALTER TABLE loan_service.loans
    ADD COLUMN IF NOT EXISTS bureau_provider VARCHAR(32),
    ADD COLUMN IF NOT EXISTS consent_reference VARCHAR(128),
    ADD COLUMN IF NOT EXISTS bureau_score INTEGER CHECK (bureau_score IS NULL OR (bureau_score BETWEEN 1 AND 1900)),
    ADD COLUMN IF NOT EXISTS bureau_risk_tier VARCHAR(32),
    ADD COLUMN IF NOT EXISTS scored_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS loan_service.loan_bureau_assessments (
    id BIGSERIAL PRIMARY KEY,
    loan_id VARCHAR(64) NOT NULL,
    customer_id VARCHAR(64) NOT NULL,
    bureau_provider VARCHAR(32) NOT NULL,
    consent_reference VARCHAR(128) NOT NULL,
    bureau_score INTEGER NOT NULL CHECK (bureau_score BETWEEN 1 AND 1900),
    bureau_risk_tier VARCHAR(32) NOT NULL,
    scored_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_loan_bureau_assessments_loan_id
    ON loan_service.loan_bureau_assessments (loan_id, scored_at DESC);

CREATE TABLE IF NOT EXISTS loan_service.bureau_scoring_idempotency (
    scoped_key VARCHAR(255) PRIMARY KEY,
    fingerprint VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    response_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_bureau_idempotency_expires_at
    ON loan_service.bureau_scoring_idempotency (expires_at);
