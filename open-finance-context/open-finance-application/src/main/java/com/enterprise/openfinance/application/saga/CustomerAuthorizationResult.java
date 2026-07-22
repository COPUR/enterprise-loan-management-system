package com.enterprise.openfinance.application.saga;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class CustomerAuthorizationResult {
    boolean authorized;
    String authorizationToken;
    String reason;
}
