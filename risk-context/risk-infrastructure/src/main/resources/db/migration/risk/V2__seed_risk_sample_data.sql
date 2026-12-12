INSERT INTO risk_assessments (assessment_id, transaction_id, amount, currency, score, decision, assessed_at)
VALUES ('RSK-SAMPLE-001', 'TX-SAMPLE-RSK-001', 500.0000, 'AED', 15, 'ALLOW', CURRENT_TIMESTAMP)
ON CONFLICT (transaction_id) DO NOTHING;

INSERT INTO risk_assessment_reasons (risk_assessment_pk, reason)
SELECT r.pk, 'LOW_RISK_BASELINE'
FROM risk_assessments r
WHERE r.transaction_id = 'TX-SAMPLE-RSK-001'
  AND NOT EXISTS (
    SELECT 1
    FROM risk_assessment_reasons rr
    WHERE rr.risk_assessment_pk = r.pk
      AND rr.reason = 'LOW_RISK_BASELINE'
);
