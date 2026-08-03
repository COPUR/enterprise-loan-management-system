CREATE SCHEMA IF NOT EXISTS consent_authorization;

CREATE TABLE consent_authorization.consents (
    consent_id VARCHAR(80) PRIMARY KEY,
    customer_id VARCHAR(120) NOT NULL,
    participant_id VARCHAR(120) NOT NULL,
    purpose VARCHAR(500) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    authorized_at TIMESTAMP WITH TIME ZONE,
    revoked_at TIMESTAMP WITH TIME ZONE,
    revocation_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_consent_expiry CHECK (expires_at > created_at),
    CONSTRAINT chk_consent_status CHECK (status IN ('PENDING', 'AUTHORIZED', 'REVOKED', 'EXPIRED'))
);

CREATE TABLE consent_authorization.consent_scopes (
    consent_id VARCHAR(80) NOT NULL,
    scope VARCHAR(80) NOT NULL,
    PRIMARY KEY (consent_id, scope),
    CONSTRAINT fk_consent_scope_consent
        FOREIGN KEY (consent_id)
        REFERENCES consent_authorization.consents (consent_id)
        ON DELETE CASCADE
);

CREATE INDEX idx_consents_customer_created
    ON consent_authorization.consents (customer_id, created_at DESC);

CREATE INDEX idx_consents_participant_status
    ON consent_authorization.consents (participant_id, status);

CREATE TABLE consent_authorization.authorization_code_grants (
    code VARCHAR(128) PRIMARY KEY,
    client_id VARCHAR(120) NOT NULL,
    redirect_uri VARCHAR(1000) NOT NULL,
    scope VARCHAR(1000) NOT NULL,
    consent_id VARCHAR(80) NOT NULL,
    code_challenge VARCHAR(128) NOT NULL,
    code_challenge_method VARCHAR(16) NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed BOOLEAN NOT NULL DEFAULT FALSE,
    consumed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_authorization_code_consent
        FOREIGN KEY (consent_id)
        REFERENCES consent_authorization.consents (consent_id),
    CONSTRAINT chk_authorization_code_expiry CHECK (expires_at > issued_at),
    CONSTRAINT chk_authorization_code_consumption
        CHECK ((consumed = FALSE AND consumed_at IS NULL) OR (consumed = TRUE AND consumed_at IS NOT NULL))
);

CREATE INDEX idx_authorization_codes_expiry
    ON consent_authorization.authorization_code_grants (expires_at);

CREATE TABLE consent_authorization.internal_token_sessions (
    jti VARCHAR(120) PRIMARY KEY,
    subject VARCHAR(160) NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    active BOOLEAN NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_internal_token_expiry CHECK (expires_at > issued_at)
);

CREATE INDEX idx_internal_token_subject_active
    ON consent_authorization.internal_token_sessions (subject, active, expires_at);

CREATE TABLE consent_authorization.internal_system_secrets (
    id UUID PRIMARY KEY,
    secret_key VARCHAR(120) NOT NULL UNIQUE,
    masked_value VARCHAR(256) NOT NULL,
    secret_hash VARCHAR(256) NOT NULL,
    hash_salt VARCHAR(128) NOT NULL,
    classification VARCHAR(80) NOT NULL,
    version_number BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE consent_authorization.event_outbox (
    id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    aggregate_type VARCHAR(120) NOT NULL,
    aggregate_id VARCHAR(160) NOT NULL,
    event_type VARCHAR(160) NOT NULL,
    contract_name VARCHAR(200) NOT NULL,
    contract_version VARCHAR(32) NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    tenant_id VARCHAR(120) NOT NULL,
    correlation_id VARCHAR(160) NOT NULL,
    causation_id VARCHAR(160),
    traceparent VARCHAR(160),
    data_classification VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX idx_consent_outbox_aggregate_order
    ON consent_authorization.event_outbox (aggregate_id, occurred_at, id);

CREATE INDEX idx_consent_outbox_retention
    ON consent_authorization.event_outbox (created_at);

COMMENT ON TABLE consent_authorization.event_outbox IS
    'Append-only transactional outbox captured by Debezium; publication state is held in the WAL, not this table.';
