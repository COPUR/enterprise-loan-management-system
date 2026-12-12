INSERT INTO payment_processing.payment_transfers (
    payment_id,
    customer_id,
    from_account_id,
    to_account_id,
    amount,
    fee,
    currency,
    payment_type,
    status,
    description,
    failure_reason,
    created_at,
    completed_at,
    updated_at,
    version
)
VALUES (
    'PAY-SAMPLE-001',
    'CUST-SAMPLE-001',
    'ACC-SAMPLE-FROM',
    'ACC-SAMPLE-TO',
    250.00,
    2.50,
    'AED',
    'TRANSFER',
    'COMPLETED',
    'Schema contract sample payment',
    NULL,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP,
    0
)
ON CONFLICT (payment_id) DO NOTHING;
