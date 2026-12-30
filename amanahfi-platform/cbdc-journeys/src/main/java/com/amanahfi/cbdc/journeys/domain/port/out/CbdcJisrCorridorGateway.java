package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrCorridor;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Hexagonal port for Jisr bilateral corridor settlement messages (ISO 20022 pacs.008/pacs.002 mapping).
 */
public interface CbdcJisrCorridorGateway {

    BilateralSettlementReceipt settleBilateral(BilateralSettlementCommand command);

    record BilateralSettlementCommand(
            String settlementId,
            CbdcJisrCorridor corridor,
            String sourceWalletId,
            String counterpartyCbCode,
            String counterpartyWalletRef,
            BigInteger sourceAmountMinor,
            String traceparent
    ) {
    }

    record BilateralSettlementReceipt(
            String jisrTxRef,
            long fxRateBps,
            BigInteger targetAmountMinor,
            boolean dryRun,
            String messageStandard,
            Instant settledAt
    ) {
    }
}
