package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentRevocationResult {
    ConsentId consentId;
    boolean revoked;
    ConsentStatus status;
    String interactionId;
    String revocationReason;
    String failureReason;
    java.time.LocalDateTime revokedAt;
}
