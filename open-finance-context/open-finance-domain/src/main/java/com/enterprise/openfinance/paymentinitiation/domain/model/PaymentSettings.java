package com.enterprise.openfinance.paymentinitiation.domain.model;

import java.time.Duration;

public record PaymentSettings(Duration idempotencyTtl) {

    /** Minimum idempotency key retention; the durable binding itself never expires. */
    private static final Duration MINIMUM_IDEMPOTENCY_RETENTION = Duration.ofHours(24);

    public PaymentSettings {
        if (idempotencyTtl == null || idempotencyTtl.isNegative() || idempotencyTtl.isZero()) {
            throw new IllegalArgumentException("idempotencyTtl must be positive");
        }
        if (idempotencyTtl.compareTo(MINIMUM_IDEMPOTENCY_RETENTION) < 0) {
            throw new IllegalArgumentException("idempotencyTtl must be at least 24 hours");
        }
    }
}
