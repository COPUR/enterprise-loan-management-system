package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentUsageRequest {
    ConsentId consentId;
    String dataType;
    long dataSize;
}
