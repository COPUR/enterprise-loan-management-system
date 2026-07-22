package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;

@Value
@Builder
public class ConsentDataAccessContext {
    ConsentId consentId;
    String dataType;
    long dataSize;
    Instant accessedAt;
}
