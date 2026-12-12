package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcProgrammableEscrowResult(
        String escrowId,
        String executionId,
        String sourceWalletId,
        String beneficiaryWalletId,
        CbdcProgrammableEscrow.ProgramKind programKind,
        String conditionType,
        String allowedMerchantCategory,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        CbdcProgrammableEscrow.Status status,
        BigInteger sourceBalanceAfterMinor,
        BigInteger beneficiaryBalanceAfterMinor,
        String auditId,
        String confirmationEventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcProgrammableEscrowResult asReplay() {
        return new CbdcProgrammableEscrowResult(
                escrowId, executionId, sourceWalletId, beneficiaryWalletId, programKind, conditionType,
                allowedMerchantCategory, amountMinor, sweptToDepositMinor, currency, status,
                sourceBalanceAfterMinor, beneficiaryBalanceAfterMinor, auditId, confirmationEventId,
                traceparent, true, occurredAt
        );
    }
}
