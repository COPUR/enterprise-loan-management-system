CREATE TABLE IF NOT EXISTS risk_assessments (
    pk BIGSERIAL PRIMARY KEY,
    assessment_id VARCHAR(64) NOT NULL UNIQUE,
    transaction_id VARCHAR(128) NOT NULL UNIQUE,
    amount NUMERIC(19, 4) NOT NULL CHECK (amount > 0),
    currency VARCHAR(3) NOT NULL,
    score INT NOT NULL CHECK (score >= 0 AND score <= 100),
    decision VARCHAR(32) NOT NULL,
    assessed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS risk_assessment_reasons (
    risk_assessment_pk BIGINT NOT NULL REFERENCES risk_assessments (pk) ON DELETE CASCADE,
    reason VARCHAR(255) NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_risk_assessments_decision_assessed
    ON risk_assessments (decision, assessed_at DESC);
