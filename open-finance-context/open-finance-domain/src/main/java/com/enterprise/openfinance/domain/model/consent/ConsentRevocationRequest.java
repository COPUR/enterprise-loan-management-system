package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentRevocationRequest {
    ConsentId consentId;
    String revocationReason;
    String interactionId;
    String revokedBy;
    String ipAddress;
}
