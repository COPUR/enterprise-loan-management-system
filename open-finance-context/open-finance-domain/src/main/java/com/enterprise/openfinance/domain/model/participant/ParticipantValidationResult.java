package com.enterprise.openfinance.domain.model.participant;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ParticipantValidationResult {
    boolean isValid;
    String validationMessage;

    public static ParticipantValidationResult valid() {
        return new ParticipantValidationResult(true, null);
    }

    public static ParticipantValidationResult invalid(String message) {
        return new ParticipantValidationResult(false, message);
    }
}
