package com.enterprise.openfinance.domain.model.consent;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ConsentCleanupResult {
    int processedCount;
    int failedCount;
    java.time.Instant cleanupTimestamp;
}
