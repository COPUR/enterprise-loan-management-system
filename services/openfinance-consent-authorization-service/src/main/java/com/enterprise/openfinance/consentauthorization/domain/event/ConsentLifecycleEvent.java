package com.enterprise.openfinance.consentauthorization.domain.event;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record ConsentLifecycleEvent(
        UUID eventId,
        ConsentEventType eventType,
        String consentId,
        String customerId,
        String participantId,
        Set<String> scopes,
        ConsentStatus status,
        String revocationReason,
        Instant occurredAt) {

    public ConsentLifecycleEvent {
        scopes = Set.copyOf(scopes);
    }

    /**
     * The EXPIRED fact of an expired consent. Its time is the expiry instant, not the time the expiry was noticed,
     * so the event id ({@code consentId:EXPIRED:expiresAt}) is the same on every pod, retry and path, and the outbox
     * primary and idempotency keys deduplicate it (XD-16).
     */
    public static ConsentLifecycleEvent expired(Consent consent) {
        if (consent.getStatus() != ConsentStatus.EXPIRED) {
            throw new IllegalArgumentException("an EXPIRED fact requires an expired consent");
        }
        return from(consent, ConsentEventType.EXPIRED, consent.getExpiresAt());
    }

    public static ConsentLifecycleEvent from(Consent consent, ConsentEventType eventType, Instant occurredAt) {
        String eventIdentity = consent.getConsentId() + ':' + eventType + ':' + occurredAt;
        return new ConsentLifecycleEvent(
                UUID.nameUUIDFromBytes(eventIdentity.getBytes(StandardCharsets.UTF_8)),
                eventType,
                consent.getConsentId(),
                consent.getCustomerId(),
                consent.getParticipantId(),
                consent.getScopes(),
                consent.getStatus(),
                consent.getRevocationReason(),
                occurredAt);
    }
}
