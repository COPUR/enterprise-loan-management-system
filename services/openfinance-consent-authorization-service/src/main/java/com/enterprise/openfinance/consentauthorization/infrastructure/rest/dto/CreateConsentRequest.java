package com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Set;

/**
 * Presence checks only; shapes and sizes are enforced by {@code CreateConsentCommand}. A {@code null} scope entry is
 * rejected here, because the controller's normalization cannot handle it.
 */
public record CreateConsentRequest(
        @NotBlank String customerId,
        @NotBlank String participantId,
        @NotEmpty Set<@NotNull String> scopes,
        @NotBlank String purpose,
        @NotNull Instant expiresAt
) {
}
