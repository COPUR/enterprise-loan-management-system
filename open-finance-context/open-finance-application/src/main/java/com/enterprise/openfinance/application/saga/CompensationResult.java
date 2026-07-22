package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaId;
import lombok.Builder;
import lombok.Data;
import java.time.Instant;
import java.util.List;

@Data
@Builder
public class CompensationResult {
    SagaId sagaId;
    int totalCompensations;
    int successfulCompensations;
    List<CompensationFailure> failedCompensations;
    Instant startedAt;
    Instant completedAt;
    
    public boolean isFullyCompensated() {
        return failedCompensations == null || failedCompensations.isEmpty();
    }
}
