package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;

@Value
@Builder
public class ConsentAuthorizationResult {
    com.enterprise.openfinance.application.saga.model.SagaId sagaId;
    ConsentId consentId;
    CustomerId customerId;
    ParticipantId participantId;
    ConsentAuthorizationStatus status;
    String message;
    Instant completedAt;
    Instant authorizedAt;
    java.util.List<String> completedSteps;
    long executionTimeMs;
    String failureReason;
    Instant failedAt;
}
