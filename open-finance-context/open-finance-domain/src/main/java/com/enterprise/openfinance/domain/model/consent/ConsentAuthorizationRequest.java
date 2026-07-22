package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentAuthorizationRequest {
    ConsentId consentId;
    String authorizationCode;
    String interactionId;
    com.enterprise.shared.domain.CustomerId customerId;
    String authorizationMethod;
    String userAgent;
    String ipAddress;
}
