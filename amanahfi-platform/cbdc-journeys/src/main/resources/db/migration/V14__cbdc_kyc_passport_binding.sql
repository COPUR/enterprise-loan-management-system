ALTER TABLE cbdc_kyc_records
    ADD COLUMN IF NOT EXISTS passport_country VARCHAR(3);

ALTER TABLE cbdc_kyc_records
    ADD COLUMN IF NOT EXISTS passport_hash VARCHAR(64);
