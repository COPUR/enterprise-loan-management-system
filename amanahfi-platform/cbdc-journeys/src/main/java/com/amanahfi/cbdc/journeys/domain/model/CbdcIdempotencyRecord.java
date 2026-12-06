package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;

public record CbdcIdempotencyRecord(
        String operation,
        String idempotencyKey,
        String requestHash,
        boolean denied,
        int httpStatus,
        String errorCode,
        String errorDetail,
        String responseJson,
        Instant createdAt,
        Instant expiresAt
) {
}
