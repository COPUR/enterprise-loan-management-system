-- LN-14: Loan restructuring status/rate constraints, restructured principal persistence, audit trail, and durable atomic idempotency
ALTER TABLE loan_service.loans
    DROP CONSTRAINT IF EXISTS chk_loan_status;

ALTER TABLE loan_service.loans
    ADD CONSTRAINT chk_loan_status CHECK (
        status IN (
            'CREATED',
            'PENDING',
            'PENDING_APPROVAL',
            'APPROVED',
            'DISBURSED',
            'ACTIVE',
            'RESTRUCTURED',
            'FULLY_PAID',
            'COMPLETED',
            'REJECTED',
            'CANCELLED',
            'DEFAULTED',
            'WRITTEN_OFF'
        )
    );

ALTER TABLE loan_service.loans
    DROP CONSTRAINT IF EXISTS chk_interest_rate;

ALTER TABLE loan_service.loans
    ALTER COLUMN interest_rate TYPE DECIMAL(7, 4);

ALTER TABLE loan_service.loans
    ADD CONSTRAINT chk_interest_rate CHECK (interest_rate >= 0.0000 AND interest_rate <= 100.0000);

ALTER TABLE loan_service.loans
    ADD COLUMN IF NOT EXISTS restructured_base_principal DECIMAL(19, 2),
    ADD COLUMN IF NOT EXISTS restructured_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS loan_service.loan_restructurings (
    id BIGSERIAL PRIMARY KEY,
    loan_id VARCHAR(64) NOT NULL,
    customer_id VARCHAR(64) NOT NULL,
    approved_by VARCHAR(120) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    previous_term INTEGER NOT NULL CHECK (previous_term BETWEEN 1 AND 60),
    new_term INTEGER NOT NULL CHECK (new_term BETWEEN 6 AND 60),
    previous_rate DECIMAL(7, 4) NOT NULL CHECK (previous_rate >= 0.0000 AND previous_rate <= 100.0000),
    new_rate DECIMAL(7, 4) NOT NULL CHECK (new_rate >= 0.0000 AND new_rate <= 100.0000),
    restructured_principal DECIMAL(19, 2) NOT NULL CHECK (restructured_principal > 0),
    restructure_date DATE NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_loan_restructurings_loan_id
    ON loan_service.loan_restructurings (loan_id, created_at DESC);

CREATE TABLE IF NOT EXISTS loan_service.loan_restructuring_idempotency (
    scoped_key VARCHAR(255) PRIMARY KEY,
    fingerprint VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    response_json TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_loan_restructuring_idempotency_expires_at
    ON loan_service.loan_restructuring_idempotency (expires_at);
