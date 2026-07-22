package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentCreationResult {
    ConsentId consentId;
    ConsentStatus status;
    java.time.LocalDateTime expiresAt;
    String interactionId;
}
