package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaId;
import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import java.util.concurrent.CompletableFuture;

public interface AuditService {
    CompletableFuture<Void> recordConsentAuthorized(
            ConsentId consentId,
            CustomerId customerId,
            ParticipantId participantId,
            SagaId sagaId);

    void recordSagaCompensationFailed(SagaId sagaId, ConsentId consentId, Throwable compensationError);

    void recordSagaCompensationCompleted(SagaId sagaId, ConsentId consentId);

    CompletableFuture<Void> recordDataAccess(
            ConsentId consentId,
            CustomerId customerId,
            ParticipantId participantId,
            java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> requestedScopes,
            java.util.List<String> dataSources,
            java.time.Instant deliveryTimestamp,
            SagaId sagaId);
}
