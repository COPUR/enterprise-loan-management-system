package com.amanahfi.cbdc.journeys.domain.port.out;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Port for mBridge FX corridor quoting and atomic cross-border PvP settlement (real participant node or dry-run).
 */
public interface CbdcMbridgeCorridorGateway {

    record SettlementReceipt(String mbridgeTxRef, boolean dryRun, Instant settledAt) {
    }

    long quoteFxRateBps(String corridor, String sourceCurrency, String targetCurrency);

    /** Server-side authoritative sanctions screening; implementations must fail closed if unavailable. */
    boolean screenParticipantSanctioned(String targetParticipantId, String traceparent);

    SettlementReceipt settlePvp(
            String quoteId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            BigInteger targetAmountMinor,
            String targetParticipantId,
            String traceparent
    );
}
