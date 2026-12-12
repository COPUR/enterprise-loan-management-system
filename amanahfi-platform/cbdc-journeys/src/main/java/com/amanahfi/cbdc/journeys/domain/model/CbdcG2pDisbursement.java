package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

/**
 * Persisted G2P / payroll bulk CBDC disbursement batch record and allocation items (CB-08).
 */
public record CbdcG2pDisbursement(
        String batchId,
        String executionId,
        String sourceWalletId,
        ProgramType programType,
        String idempotencyKey,
        int recipientCount,
        BigInteger totalDisbursedMinor,
        BigInteger totalSweptMinor,
        String currency,
        String status,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
    public enum ProgramType {
        SALARY,
        SUBSIDY,
        SOCIAL_GRANT
    }

    public record Allocation(
            String recipientWalletId,
            BigInteger amountMinor
    ) {
    }

    public record ItemOutcome(
            String recipientWalletId,
            BigInteger creditedWalletMinor,
            BigInteger sweptToDepositMinor,
            BigInteger balanceAfterMinor
    ) {
    }

    public record Result(
            String batchId,
            String executionId,
            String sourceWalletId,
            ProgramType programType,
            int recipientCount,
            BigInteger totalDisbursedMinor,
            BigInteger totalSweptMinor,
            BigInteger sourceBalanceAfterMinor,
            String currency,
            String status,
            List<ItemOutcome> outcomes,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public Result asReplay() {
            return new Result(
                    batchId, executionId, sourceWalletId, programType, recipientCount,
                    totalDisbursedMinor, totalSweptMinor, sourceBalanceAfterMinor, currency,
                    status, outcomes, auditId, eventId, traceparent, true, occurredAt
            );
        }
    }
}
