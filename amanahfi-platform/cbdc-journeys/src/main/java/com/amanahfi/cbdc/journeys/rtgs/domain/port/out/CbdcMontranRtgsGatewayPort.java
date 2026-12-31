package com.amanahfi.cbdc.journeys.rtgs.domain.port.out;

import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsOperationType;

import java.math.BigInteger;

public interface CbdcMontranRtgsGatewayPort {

    record RtgsDispatchRequest(
            String instructionId,
            String platformCode,
            CbdcRtgsOperationType operationType,
            String lfiBicCode,
            String cbdcWalletId,
            String rtgsReserveAccountRef,
            BigInteger amountMinor,
            String currency,
            String traceparent
    ) {
    }

    record RtgsDispatchReceipt(
            String montranUetr,
            boolean simulated,
            String iso20022MessageType
    ) {
    }

    RtgsDispatchReceipt dispatchInstruction(RtgsDispatchRequest request) throws CbdcRtgsBusinessException;
}
