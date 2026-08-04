CREATE TABLE open_finance.event_dlt_audit (
    event_id UUID NOT NULL,
    consumer_group VARCHAR(160) NOT NULL,
    original_topic VARCHAR(249),
    original_partition INTEGER,
    original_offset BIGINT,
    exception_type VARCHAR(512),
    traceparent VARCHAR(160),
    observed_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (event_id, consumer_group),
    CHECK (original_partition IS NULL OR original_partition >= 0),
    CHECK (original_offset IS NULL OR original_offset >= 0)
);

CREATE INDEX idx_event_dlt_audit_observed_at
    ON open_finance.event_dlt_audit (observed_at DESC);

COMMENT ON TABLE open_finance.event_dlt_audit IS
    'Append-only operational evidence for commands routed to a dead-letter topic; payload and PII are excluded.';
