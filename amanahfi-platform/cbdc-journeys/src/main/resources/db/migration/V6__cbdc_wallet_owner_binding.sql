-- ELMS #160 P1(a): bind every Digital Dirham wallet to exactly one owner (access token sub).
ALTER TABLE cbdc_ledger_wallets ADD COLUMN IF NOT EXISTS owner_subject VARCHAR(255);

-- Backfill legacy wallets only when their mandates name exactly one holder; anything ambiguous
-- stays NULL and P2P debits from it fail closed (wallet_owner_unbound) until an operator rebinds it.
UPDATE cbdc_ledger_wallets
SET owner_subject = (
    SELECT MIN(m.agent_id) FROM cbdc_journey_mandates m WHERE m.holder_wallet_id = cbdc_ledger_wallets.wallet_id
)
WHERE owner_subject IS NULL
  AND (SELECT COUNT(DISTINCT m.agent_id) FROM cbdc_journey_mandates m
       WHERE m.holder_wallet_id = cbdc_ledger_wallets.wallet_id) = 1;

CREATE INDEX IF NOT EXISTS idx_cbdc_ledger_wallets_owner ON cbdc_ledger_wallets (owner_subject);
