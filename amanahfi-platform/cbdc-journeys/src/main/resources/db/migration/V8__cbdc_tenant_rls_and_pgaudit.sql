-- ELMS-131 (RULE-DB-14 / RULE-SEC-10): Composite (tenant_id, id) tenant-scoped CBDC compliance audit & membership tables.
-- PostgreSQL role separation (NOSUPERUSER/NOBYPASSRLS), FORCE ROW LEVEL SECURITY, and pgAudit are applied via security/database/cbdc-rls-and-pgaudit.sql.

CREATE TABLE IF NOT EXISTS cbdc_tenant_memberships (
    tenant_id VARCHAR(36) NOT NULL,
    id VARCHAR(128) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    subject_id VARCHAR(128) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, id)
);

CREATE TABLE IF NOT EXISTS cbdc_compliance_audit_events (
    tenant_id VARCHAR(36) NOT NULL,
    id VARCHAR(64) NOT NULL,
    membership_id VARCHAR(128) NOT NULL,
    actor_subject VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    resource_ref VARCHAR(128) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, id),
    CONSTRAINT fk_cbdc_audit_membership
        FOREIGN KEY (tenant_id, membership_id)
        REFERENCES cbdc_tenant_memberships (tenant_id, id)
);
