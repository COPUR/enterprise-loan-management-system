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
    com.enterprise.openfinance.application.saga.model.SagaId sagaId;
    String requestId;
    ConsentId consentId;
    CustomerId customerId;
    ParticipantId participantId;
    String encryptionMethod;
    String deliveryMethod;
    DataSharingStatus status;
    String message;
    Instant completedAt;
    Instant sharedAt;
    java.util.List<String> dataSources;
    long dataSize;
    long executionTimeMs;
    String failureReason;
    Instant failedAt;
}
