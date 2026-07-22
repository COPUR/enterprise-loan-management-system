package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;

@Value
@Builder
public class ConsentUsageResult {
    ConsentId consentId;
    Instant usageTimestamp;
    String dataType;
    long remainingUsageQuota;
}
