package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositTransfer;

import java.util.Optional;

public interface CbdcTokenisedDepositTransferRepository {
    CbdcTokenisedDepositTransfer save(CbdcTokenisedDepositTransfer transfer);
    Optional<CbdcTokenisedDepositTransfer> findByWalletIdAndIdempotencyKey(String walletId, String idempotencyKey);
}
