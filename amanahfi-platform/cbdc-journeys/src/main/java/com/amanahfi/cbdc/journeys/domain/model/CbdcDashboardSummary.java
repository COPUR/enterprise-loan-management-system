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
            BigInteger totalDailySpendMinor,
            BigInteger totalMintedMinor,
            BigInteger totalBurnedMinor,
            BigInteger reconciliationDriftMinor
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
            long outboxPendingCount,
            long outboxPublishedCount,
            long auditRejectedCount,
            int errorRateBps
    ) {
    }

    public record LedgerSupplyRow(
            BigInteger totalMintedMinor,
            BigInteger totalBurnedMinor
    ) {
    }

    public record OutboxAggregateRow(
            long pendingOrFailedCount,
            long publishedCount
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
}
