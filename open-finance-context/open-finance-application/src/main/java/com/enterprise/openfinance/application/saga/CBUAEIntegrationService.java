package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface CBUAEIntegrationService {
    CompletableFuture<RegistrationResult> registerAuthorizedConsent(
            ConsentId consentId,
            ParticipantId participantId,
            CustomerId customerId,
            java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> scopes,
            Instant authorizedTimestamp);

    void deregisterConsent(ConsentId consentId);

    interface RegistrationResult {
        boolean isSuccess();
        String getErrorMessage();
        String getErrorCode();
    }
}
