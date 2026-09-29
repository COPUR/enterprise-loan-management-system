package com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;

import java.time.Instant;
import java.util.Set;

public record ConsentResponse(
        String consentId,
        String customerId,
        String participantId,
        Set<String> scopes,
        String purpose,
        ConsentStatus status,
        Instant createdAt,
        Instant expiresAt,
        Instant authorizedAt,
        Instant revokedAt,
        String revocationReason,
        boolean active
) {
    /**
     * Status and {@code active} are derived as of {@code now}, so a consent past its expiry reads as EXPIRED even
     * before the transition is persisted, and building the response never changes the aggregate.
     */
    public static ConsentResponse from(Consent consent, Instant now) {
        return new ConsentResponse(
                consent.getConsentId(),
                consent.getCustomerId(),
                consent.getParticipantId(),
                consent.getScopes(),
                consent.getPurpose(),
                consent.statusAt(now),
                consent.getCreatedAt(),
                consent.getExpiresAt(),
                consent.getAuthorizedAt(),
                consent.getRevokedAt(),
                consent.getRevocationReason(),
                consent.isActiveAt(now));
    }
}
