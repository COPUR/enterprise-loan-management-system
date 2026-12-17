package com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto;

import java.time.Instant;

public record ErrorResponse(
        String code,
        String message,
        String interactionId,
        Instant timestamp
) {
    public static ErrorResponse of(String code, String message, String interactionId) {
        String normalized = (interactionId == null || interactionId.isBlank()) ? "missing" : interactionId;
        return new ErrorResponse(code, message, normalized, Instant.now());
    }
}
