package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface ParticipantVerificationService {
    CompletableFuture<ValidationResult> validateParticipant(
            ParticipantId participantId,
            List<String> certificates,
            String requestSignature);

    void revokeValidation(ParticipantId participantId);

    interface ValidationResult {
        boolean isSuccess();
        String getErrorMessage();
        String getErrorCode();
    }
}
