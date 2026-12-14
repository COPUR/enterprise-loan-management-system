package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcDashboardSummary(
        SupplySummary supply,
        WalletTierSummary wallets,
        TransferSummary transfers,
        GovernanceSummary governance,
        OperationalHealthSummary health,
        Instant generatedAt
) {
    public record SupplySummary(
            BigInteger totalCirculationMinor,
            BigInteger totalDepositSweptMinor,
            BigInteger totalDailySpendMinor
    ) {
    }

    public record WalletTierSummary(
            long totalWallets,
            long frozenWallets,
            long tier1Count,
            long tier2Count,
            long tier3Count,
            long tier4Count
    ) {
    }

    public record TransferSummary(
            long totalP2pCount,
            long settledP2pCount,
            long failedOrRejectedCount,
            BigInteger totalP2pVolumeMinor,
            int failureRateBps
    ) {
    }

    public record GovernanceSummary(
            long pendingHitlCount,
            long approvedHitlCount,
            long pvpSettlementCount,
            long freezeDecisionCount
    ) {
    }

    public record OperationalHealthSummary(
            String status,
            boolean dashboardEnabled,
            long outboxPendingCount
    ) {
    }

    public record WalletAggregateRow(
            long totalWallets,
            BigInteger totalCirculationMinor,
            BigInteger totalDepositSweptMinor,
            BigInteger totalDailySpendMinor,
            long frozenWallets,
            long tier1Count,
            long tier2Count,
            long tier3Count,
            long tier4Count
    ) {
    }

    public record TransferAggregateRow(
            long totalP2pCount,
            long settledP2pCount,
            long failedP2pCount,
            BigInteger totalP2pVolumeMinor
    ) {
    }

    public record HitlAggregateRow(
            long pendingHitlCount,
            long approvedHitlCount
    ) {
    }

    public record AuditAggregateRow(
            long pvpSettlementCount,
            long freezeDecisionCount,
            long rejectedDecisionCount
    ) {
    }

    public static long toLong(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number num) {
            return num.longValue();
        }
        return Long.parseLong(value.toString());
    }

    public static BigInteger toBigInteger(Object value) {
        if (value == null) {
            return BigInteger.ZERO;
        }
        if (value instanceof BigInteger bi) {
            return bi;
        }
        if (value instanceof Number num) {
            return BigInteger.valueOf(num.longValue());
        }
        return new BigInteger(value.toString());
    }
}
