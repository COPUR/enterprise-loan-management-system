package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;
import com.enterprise.shared.domain.CustomerId;

import java.util.Set;
import java.util.Map;
import java.util.HashMap;

@Value
@Builder
public class ConsentCreationRequest {
    CustomerId customerId;
    com.enterprise.openfinance.domain.model.participant.ParticipantId participantId;
    Set<ConsentScope> scopes;
    ConsentPurpose purpose;
    Integer validityDays;
    String interactionId;

    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        if (customerId != null) map.put("customerId", customerId.getValue());
        if (participantId != null) map.put("participantId", participantId.getValue());
        if (scopes != null) map.put("scopes", scopes);
        if (purpose != null) map.put("purpose", purpose.name());
        if (validityDays != null) map.put("validityDays", validityDays);
        return map;
    }
}
