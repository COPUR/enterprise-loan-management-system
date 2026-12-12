CREATE TABLE IF NOT EXISTS cbdc_mbridge_fx_quotes (
    quote_id            VARCHAR(128) PRIMARY KEY,
    wallet_id           VARCHAR(128) NOT NULL,
    corridor            VARCHAR(32) NOT NULL,
    source_currency     VARCHAR(3) NOT NULL,
    target_currency     VARCHAR(3) NOT NULL,
    source_amount_minor NUMERIC(38, 0) NOT NULL,
    fx_rate_bps         BIGINT NOT NULL,
    target_amount_minor NUMERIC(38, 0) NOT NULL,
    status              VARCHAR(32) NOT NULL,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    settled_at          TIMESTAMP WITH TIME ZONE,
    version             BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_cbdc_fxq_status CHECK (status IN ('OPEN', 'SETTLED')),
    CONSTRAINT chk_cbdc_fxq_amt CHECK (source_amount_minor > 0 AND target_amount_minor > 0 AND fx_rate_bps > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_fxq_wallet_time
    ON cbdc_mbridge_fx_quotes (wallet_id, created_at);

CREATE TABLE IF NOT EXISTS cbdc_mbridge_pvp_settlements (
    settlement_id         VARCHAR(128) PRIMARY KEY,
    execution_id          VARCHAR(128) NOT NULL,
    quote_id              VARCHAR(128) NOT NULL UNIQUE,
    source_wallet_id      VARCHAR(128) NOT NULL,
    target_participant_id VARCHAR(128) NOT NULL,
    idempotency_key       VARCHAR(128) NOT NULL,
    corridor              VARCHAR(32) NOT NULL,
    source_currency       VARCHAR(3) NOT NULL,
    target_currency       VARCHAR(3) NOT NULL,
    aed_leg_debited_minor NUMERIC(38, 0) NOT NULL,
    fx_rate_bps           BIGINT NOT NULL,
    target_amount_minor   NUMERIC(38, 0) NOT NULL,
    mbridge_tx_ref        VARCHAR(128) NOT NULL,
    dry_run               BOOLEAN NOT NULL,
    status                VARCHAR(32) NOT NULL,
    audit_id              VARCHAR(128) NOT NULL,
    event_id              VARCHAR(64) NOT NULL,
    traceparent           VARCHAR(64) NOT NULL,
    req_hash              VARCHAR(64) NOT NULL,
    response_json         TEXT,
    occurred_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_pvp_source_idem UNIQUE (source_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_pvp_amt CHECK (aed_leg_debited_minor > 0 AND target_amount_minor > 0 AND fx_rate_bps > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_pvp_source_time
    ON cbdc_mbridge_pvp_settlements (source_wallet_id, occurred_at);
