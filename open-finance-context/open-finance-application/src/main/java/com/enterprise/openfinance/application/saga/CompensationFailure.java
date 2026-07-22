package com.enterprise.openfinance.application.saga;

import lombok.Builder;
import lombok.Value;
import java.time.Instant;

@Value
@Builder
public class CompensationFailure {
    String stepName;
    String errorMessage;
    Instant failedAt;
}
