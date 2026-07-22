package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaId;
import lombok.Builder;
import lombok.Value;
import java.time.Instant;
import java.util.List;

@Value
@Builder
public class SagaRecoveryResult {
    int totalSagas;
    int successfulRecoveries;
    int failedRecoveries;
    List<SagaRecovery> recoveredSagas;
    Instant recoveryCompletedAt;

    @Value
    @Builder
    public static class SagaRecovery {
        SagaId sagaId;
        boolean success;
        String message;

        public static SagaRecovery compensated(SagaId id) {
            return builder().sagaId(id).success(true).message("Compensated").build();
        }
        public static SagaRecovery alreadyCompleted(SagaId id) {
            return builder().sagaId(id).success(true).message("Already Completed").build();
        }
        public static SagaRecovery alreadyCompensated(SagaId id) {
            return builder().sagaId(id).success(true).message("Already Compensated").build();
        }
        public static SagaRecovery failed(SagaId id, String msg) {
            return builder().sagaId(id).success(false).message(msg).build();
        }
    }
}
