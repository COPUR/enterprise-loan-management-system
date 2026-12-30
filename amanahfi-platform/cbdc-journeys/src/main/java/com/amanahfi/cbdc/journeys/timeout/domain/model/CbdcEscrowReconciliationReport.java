package com.amanahfi.cbdc.journeys.timeout.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

/**
 * Reconciliation snapshot for CBDC escrow settlements proving liquidity conservation:
 * totalEscrowMinor == totalActiveBookedMinor + totalSettledMinor + totalSweptBackMinor.
 */
public record CbdcEscrowReconciliationReport(
        Instant evaluatedAt,
        int sweptInRunCount,
        long totalCount,
        long activeBookedCount,
        long settledCount,
        long sweptBackCount,
        long expiredUnsweptCount,
        BigInteger totalEscrowMinor,
        BigInteger totalActiveBookedMinor,
        BigInteger totalSettledMinor,
        BigInteger totalSweptBackMinor,
        boolean balanced,
        List<CbdcEscrowSettlement> items
) {
}
