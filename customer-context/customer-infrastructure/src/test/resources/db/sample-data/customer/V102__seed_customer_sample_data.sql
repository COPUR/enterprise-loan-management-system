INSERT INTO customer_service.customers (
    customer_id,
    first_name,
    last_name,
    email,
    phone_number,
    credit_limit,
    used_credit,
    currency,
    status,
    created_at,
    updated_at,
    version
)
VALUES (
    'CUST-SAMPLE-001',
    'Sample',
    'Customer',
    'sample.customer@bank.example',
    '+971500000001',
    50000.00,
    0.00,
    'AED',
    'ACTIVE',
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP,
    0
)
ON CONFLICT (email) DO NOTHING;
