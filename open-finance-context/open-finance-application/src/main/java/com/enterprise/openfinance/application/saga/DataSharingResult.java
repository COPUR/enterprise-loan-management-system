package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;

@Value
@Builder
public class DataSharingResult {
    String requestId;
    ConsentId consentId;
    CustomerId customerId;
    ParticipantId participantId;
    String encryptionMethod;
    String deliveryMethod;
    String status;
    String message;
    Instant completedAt;
}
