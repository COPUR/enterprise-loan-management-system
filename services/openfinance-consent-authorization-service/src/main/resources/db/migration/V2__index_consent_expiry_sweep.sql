-- Serves the consent expiry sweep's claim (earliest due PENDING or AUTHORIZED consent, FOR UPDATE SKIP LOCKED)
-- without scanning consents that can no longer expire. Additive and backward compatible: the previous release
-- neither needs nor notices it.
CREATE INDEX idx_consents_due_expiry
    ON consent_authorization.consents (expires_at)
    WHERE status IN ('PENDING', 'AUTHORIZED');
