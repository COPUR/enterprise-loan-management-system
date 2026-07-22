package com.enterprise.openfinance.domain.event;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Data
@Builder
public class ParticipantOnboardedEvent implements DomainEvent {
    private final ParticipantId participantId;
    private final String legalName;
    private final com.enterprise.openfinance.domain.model.participant.ParticipantRole role;
    @Builder.Default
    private final Instant occurredAt = Instant.now();
    @Builder.Default
    private final String correlationId = UUID.randomUUID().toString();
    @Builder.Default
    private final String causationId = UUID.randomUUID().toString();

    @Override
    public String getAggregateId() {
        return participantId.getValue();
    }

    @Override
    public String getAggregateType() {
        return "Participant";
    }

    @Override
    public Map<String, Object> getData() {
        return Map.of(
            "participantId", participantId.getValue(),
            "legalName", legalName,
            "role", role,
            "onboardedAt", occurredAt
        );
    }

    
}