package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface ConsentValidationService {
    CompletableFuture<VerificationResult> verifyConsentRequest(
            CustomerId customerId,
            ParticipantId participantId,
            java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> scopes,
            com.enterprise.openfinance.domain.model.consent.ConsentPurpose purpose,
            java.time.LocalDateTime expirationDate);

    CompletableFuture<Void> createPendingConsent(
            ConsentId consentId,
            CustomerId customerId,
            ParticipantId participantId,
            java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> scopes,
            com.enterprise.openfinance.domain.model.consent.ConsentPurpose purpose,
            java.time.LocalDateTime expirationDate);

    void deleteConsent(ConsentId consentId);

    CompletableFuture<Void> activateConsent(
            ConsentId consentId,
            Instant authorizedAt,
            java.time.LocalDateTime expirationDate);

    CompletableFuture<VerificationResult> validateConsentForDataAccess(
            ConsentId consentId,
            ParticipantId participantId,
            java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> requestedScopes,
            CustomerId customerId,
            Instant validationTime);

    CompletableFuture<Void> updateConsentUsage(
            ConsentId consentId,
            java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> requestedScopes,
            long dataSize,
            Instant usageTime);

    interface VerificationResult {
        boolean isValid();
        java.util.Set<String> getViolations();
    }
}
