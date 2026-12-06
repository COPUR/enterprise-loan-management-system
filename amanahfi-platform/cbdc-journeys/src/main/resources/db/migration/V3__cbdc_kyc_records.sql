CREATE TABLE IF NOT EXISTS cbdc_kyc_records (
    subject VARCHAR(128) PRIMARY KEY,
    kyc_status VARCHAR(16) NOT NULL,
    verified_by VARCHAR(128) NOT NULL,
    verification_ref VARCHAR(128) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT
);
