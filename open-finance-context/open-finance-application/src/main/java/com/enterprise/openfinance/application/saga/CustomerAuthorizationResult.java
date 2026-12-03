package com.enterprise.openfinance.application.saga;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class CustomerAuthorizationResult {
    boolean authorized;
    boolean timeout;
    String authorizationToken;
    String reason;
    com.enterprise.openfinance.domain.model.consent.ConsentId consentId;
    java.time.Instant authorizedAt;

    public static CustomerAuthorizationResult authorized(com.enterprise.openfinance.domain.model.consent.ConsentId consentId, java.time.Instant authorizedAt) {
        return CustomerAuthorizationResult.builder()
                .authorized(true)
                .timeout(false)
                .consentId(consentId)
                .authorizedAt(authorizedAt)
                .build();
    }

    public static CustomerAuthorizationResult timeout(com.enterprise.openfinance.domain.model.consent.ConsentId consentId) {
        return CustomerAuthorizationResult.builder()
                .authorized(false)
                .timeout(true)
                .consentId(consentId)
                .reason("TIMEOUT")
                .build();
    }
}
