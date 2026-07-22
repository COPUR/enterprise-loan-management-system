package com.enterprise.openfinance.domain.event;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Data
@Builder
public class ParticipantValidatedEvent implements DomainEvent {
    private final ParticipantId participantId;
    private final boolean isValid;
    private final String validationDetails;
    private final Instant occurredAt;
    private final String correlationId;
    private final String causationId;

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
            "isValid", isValid,
            "validationDetails", validationDetails,
            "validatedAt", occurredAt
        );
    }

    
}