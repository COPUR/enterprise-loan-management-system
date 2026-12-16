package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

public record CbdcSupervisoryReportResult(
        String reportId,
        String observerSubject,
        long totalWallets,
        long activeWallets,
        long frozenWallets,
        List<String> frozenWalletIds,
        BigInteger onlineCirculationMinor,
        BigInteger offlineFloatMinor,
        BigInteger totalCirculationMinor,
        BigInteger totalDailySpentMinor,
        long settledInterbankCount,
        long auditedDecisionCount,
        List<String> nearDailyLimitWalletIds,
        String auditId,
        String eventId,
        String traceparent,
        Instant observedAt
) {
    public static CbdcSupervisoryReportResult fromSnapshot(
            CbdcSupervisorySnapshot s,
            String observerSubject,
            String auditId,
            String eventId,
            String traceparent
    ) {
        return new CbdcSupervisoryReportResult(
                s.reportId(),
                observerSubject,
                s.totalWallets(),
                s.activeWallets(),
                s.frozenWallets(),
                s.frozenWalletIds(),
                s.onlineCirculationMinor(),
                s.offlineFloatMinor(),
                s.totalCirculationMinor(),
                s.totalDailySpentMinor(),
                s.settledInterbankCount(),
                s.auditedDecisionCount(),
                s.nearDailyLimitWalletIds(),
                auditId,
                eventId,
                traceparent,
                s.observedAt()
        );
    }
}
