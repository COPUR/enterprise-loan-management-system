package com.amanahfi.cbdc.journeys.jisrkz.domain.port.out;

import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;

import java.math.BigInteger;

/**
 * Outbound hexagonal port to the Jisr UAE–Kazakhstan (NBK lead participant) multi-CBDC settlement bridge.
 * Called strictly outside any open local database transaction (BIAN Rule 5: no remote calls while holding DB locks).
 */
public interface CbdcJisrKazakhstanGatewayPort {

    record GatewayDispatchRequest(
            String settlementId,
            String corridorId,
            String leadParticipantCbCode,
            String participantBankCode,
            String sourceWalletId,
            String counterpartyWalletRef,
            BigInteger sourceAmountMinor,
            String sourceCurrency,
            BigInteger targetAmountMinor,
            String targetCurrency,
            long fxRateBps,
            String traceparent
    ) {
    }

    record GatewayDispatchReceipt(
            String jisrGatewayRef,
            boolean dryRun,
            String iso20022MessageType
    ) {
    }

    GatewayDispatchReceipt dispatchSettlement(GatewayDispatchRequest request)
            throws CbdcJisrKazakhstanBusinessException;
}
