package com.bank.compliance.domain.port.in;

import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;

import java.util.Optional;

public interface ComplianceScreeningUseCase {
    ComplianceResult screen(ComplianceScreeningCommand command);

    TieredComplianceOutcome screenTiered(ComplianceScreeningCommand command, String traceparent);

    Optional<ComplianceResult> findByTransactionId(String transactionId);

    default int recoverPendingOffloads(int maxBatch) {
        return 0;
    }
}
