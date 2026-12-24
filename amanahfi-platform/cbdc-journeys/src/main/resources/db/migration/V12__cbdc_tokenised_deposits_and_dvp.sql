CREATE TABLE IF NOT EXISTS cbdc_tokenised_deposit_accounts (
    token_account_id        VARCHAR(128) PRIMARY KEY,
    wallet_id               VARCHAR(128) NOT NULL,
    issuer_bank_code        VARCHAR(64) NOT NULL,
    currency                VARCHAR(3) NOT NULL,
    tokenised_balance_minor NUMERIC(38, 0) NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    version                 BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_cbdc_tok_dep_wallet_issuer_curr UNIQUE (wallet_id, issuer_bank_code, currency),
    CONSTRAINT chk_cbdc_tok_dep_bal CHECK (tokenised_balance_minor >= 0)
);

CREATE TABLE IF NOT EXISTS cbdc_tokenised_deposit_transfers (
    conversion_id           VARCHAR(128) PRIMARY KEY,
    execution_id            VARCHAR(128) NOT NULL,
    token_account_id        VARCHAR(128) NOT NULL,
    wallet_id               VARCHAR(128) NOT NULL,
    issuer_bank_code        VARCHAR(64) NOT NULL,
    direction               VARCHAR(32) NOT NULL,
    idempotency_key         VARCHAR(128) NOT NULL,
    currency                VARCHAR(3) NOT NULL,
    amount_minor            NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor  NUMERIC(38, 0) NOT NULL,
    audit_id                VARCHAR(128) NOT NULL,
    event_id                VARCHAR(64) NOT NULL,
    traceparent             VARCHAR(64) NOT NULL,
    req_hash                VARCHAR(64) NOT NULL,
    response_json           TEXT,
    occurred_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_tok_conv_wallet_idem UNIQUE (wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_tok_conv_dir CHECK (direction IN ('MINT_TOKENISED_DEPOSIT', 'REDEEM_TO_CBDC')),
    CONSTRAINT chk_cbdc_tok_conv_amt CHECK (amount_minor > 0 AND swept_to_deposit_minor >= 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_tok_conv_wallet_time
    ON cbdc_tokenised_deposit_transfers (wallet_id, occurred_at);

CREATE TABLE IF NOT EXISTS cbdc_tokenised_asset_dvp (
    dvp_order_id         VARCHAR(128) PRIMARY KEY,
    execution_id         VARCHAR(128) NOT NULL,
    buyer_wallet_id      VARCHAR(128) NOT NULL,
    seller_wallet_id     VARCHAR(128) NOT NULL,
    idempotency_key      VARCHAR(128) NOT NULL,
    asset_registry_id    VARCHAR(64) NOT NULL,
    asset_id             VARCHAR(128) NOT NULL,
    asset_quantity_units NUMERIC(38, 0) NOT NULL,
    cash_amount_minor    NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor NUMERIC(38, 0) NOT NULL,
    currency             VARCHAR(3) NOT NULL,
    custody_tx_ref       VARCHAR(128) NOT NULL,
    dry_run              BOOLEAN NOT NULL,
    status               VARCHAR(32) NOT NULL,
    audit_id             VARCHAR(128) NOT NULL,
    event_id             VARCHAR(64) NOT NULL,
    traceparent          VARCHAR(64) NOT NULL,
    req_hash             VARCHAR(64) NOT NULL,
    response_json        TEXT,
    occurred_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_dvp_buyer_idem UNIQUE (buyer_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_dvp_status CHECK (status IN ('SETTLED')),
    CONSTRAINT chk_cbdc_dvp_amt CHECK (asset_quantity_units > 0 AND cash_amount_minor > 0 AND swept_to_deposit_minor >= 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_dvp_buyer_time
    ON cbdc_tokenised_asset_dvp (buyer_wallet_id, occurred_at);
