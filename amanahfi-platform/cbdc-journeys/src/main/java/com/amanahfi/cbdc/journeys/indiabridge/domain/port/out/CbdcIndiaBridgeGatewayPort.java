package com.amanahfi.cbdc.journeys.indiabridge.domain.port.out;

import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;

import java.math.BigInteger;

public interface CbdcIndiaBridgeGatewayPort {

    record GatewayDispatchRequest(
            String settlementId,
            String corridorId,
            String partnerCentralBankCode,
            String participantBankCode,
            String sourceWalletId,
            String counterpartyDigitalRupeeRef,
            BigInteger sourceAmountMinor,
            String sourceCurrency,
            String quoteId,
            BigInteger targetAmountMinor,
            String targetCurrency,
            long fxRateBps,
            String traceparent
    ) {
    }

    record GatewayDispatchReceipt(
            String rbiBridgeRef,
            boolean simulatedLedger,
            String iso20022MessageType
    ) {
    }

    GatewayDispatchReceipt dispatchPvpSettlement(GatewayDispatchRequest request)
            throws CbdcIndiaBridgeBusinessException;
}
