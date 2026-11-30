CREATE SCHEMA IF NOT EXISTS amanahfi_compliance;

CREATE TABLE IF NOT EXISTS amanahfi_compliance.compliance_checks (
    check_id VARCHAR(160) PRIMARY KEY,
    entity_id VARCHAR(160) NOT NULL,
    check_type VARCHAR(80) NOT NULL,
    compliance_type VARCHAR(80) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(80) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    completed_at TIMESTAMP,
    rejected_at TIMESTAMP,
    assigned_at TIMESTAMP,
    screening_completed_at TIMESTAMP,
    screening_failure_reason VARCHAR(1000),
    archived_at TIMESTAMP,
    assigned_officer_id VARCHAR(160),
    assignment_notes VARCHAR(1000),
    completion_notes VARCHAR(1000),
    rejection_reason VARCHAR(1000),
    archive_reason VARCHAR(1000),
    automated BOOLEAN NOT NULL,
    requires_manual_review BOOLEAN NOT NULL,
    requires_shariah_board_review BOOLEAN NOT NULL,
    final_risk_score VARCHAR(40),
    transaction_amount NUMERIC(19, 2),
    transaction_currency CHAR(3),
    screening_id VARCHAR(160),
    screening_provider_id VARCHAR(160),
    screening_risk_score VARCHAR(40),
    screening_summary VARCHAR(2000),
    screening_findings JSONB,
    watchlist_matches JSONB,
    screening_recommendations JSONB,
    screening_date TIMESTAMP,
    archived BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS amanahfi_compliance.compliance_violations (
    violation_id VARCHAR(160) PRIMARY KEY,
    compliance_check_id VARCHAR(160) NOT NULL
        REFERENCES amanahfi_compliance.compliance_checks(check_id) ON DELETE CASCADE,
    violation_type VARCHAR(80) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    severity_level VARCHAR(40) NOT NULL,
    detected_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_amanahfi_compliance_entity_created
    ON amanahfi_compliance.compliance_checks (entity_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_amanahfi_compliance_review
    ON amanahfi_compliance.compliance_checks (status, requires_manual_review)
    WHERE archived = FALSE;
CREATE INDEX IF NOT EXISTS idx_amanahfi_compliance_officer
    ON amanahfi_compliance.compliance_checks (assigned_officer_id, status);
