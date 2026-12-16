package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * CB-17: CBUAE supervisory observer node point-in-time snapshot aggregating ledger circulation, frozen wallets, and limit pressure.
 */
public record CbdcSupervisorySnapshot(
        String reportId,
        long activeWallets,
        long frozenWallets,
        List<String> frozenWalletIds,
        BigInteger onlineCirculationMinor,
        BigInteger offlineFloatMinor,
        BigInteger totalDailySpentMinor,
        long settledInterbankCount,
        long auditedDecisionCount,
        List<String> nearDailyLimitWalletIds,
        Instant observedAt
) {
    public static CbdcSupervisorySnapshot capture(
            String reportId,
            long activeWallets,
            long frozenWallets,
            List<String> frozenWalletIds,
            BigInteger onlineCirculationMinor,
            BigInteger offlineFloatMinor,
            BigInteger totalDailySpentMinor,
            long settledInterbankCount,
            long auditedDecisionCount,
            List<String> nearDailyLimitWalletIds,
            Instant observedAt
    ) {
        if (reportId == null || reportId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "reportId is required");
        }
        Objects.requireNonNull(observedAt, "observedAt is required");
        return new CbdcSupervisorySnapshot(
                reportId.trim(),
                Math.max(0L, activeWallets),
                Math.max(0L, frozenWallets),
                frozenWalletIds == null ? List.of() : List.copyOf(frozenWalletIds),
                onlineCirculationMinor == null ? BigInteger.ZERO : onlineCirculationMinor,
                offlineFloatMinor == null ? BigInteger.ZERO : offlineFloatMinor,
                totalDailySpentMinor == null ? BigInteger.ZERO : totalDailySpentMinor,
                Math.max(0L, settledInterbankCount),
                Math.max(0L, auditedDecisionCount),
                nearDailyLimitWalletIds == null ? List.of() : List.copyOf(nearDailyLimitWalletIds),
                observedAt
        );
    }

    public long totalWallets() {
        return activeWallets + frozenWallets;
    }

    public BigInteger totalCirculationMinor() {
        return onlineCirculationMinor.add(offlineFloatMinor);
    }
}
