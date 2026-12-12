INSERT INTO compliance_results (result_id, transaction_id, customer_id, decision, checked_at)
VALUES ('RES-SAMPLE-001', 'TX-SAMPLE-CMP-001', 'CUST-SAMPLE-001', 'PASS', CURRENT_TIMESTAMP)
ON CONFLICT (transaction_id) DO NOTHING;

INSERT INTO compliance_result_reasons (compliance_result_fk, reason)
SELECT r.id, 'COMPLIANT'
FROM compliance_results r
WHERE r.transaction_id = 'TX-SAMPLE-CMP-001'
  AND NOT EXISTS (
    SELECT 1
    FROM compliance_result_reasons rr
    WHERE rr.compliance_result_fk = r.id
      AND rr.reason = 'COMPLIANT'
);
