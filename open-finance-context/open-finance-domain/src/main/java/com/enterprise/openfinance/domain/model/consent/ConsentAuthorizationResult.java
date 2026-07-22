package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentAuthorizationResult {
    ConsentId consentId;
    boolean authorized;
    ConsentStatus status;
    java.time.LocalDateTime expiresAt;
    java.time.LocalDateTime authorizedAt;
    String interactionId;
}
