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
