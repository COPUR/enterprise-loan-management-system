package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.TransferAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;

import java.util.Optional;

public interface CbdcP2pTransferRepository {

    Optional<CbdcP2pTransfer> findByTransferId(String transferId);

    Optional<CbdcP2pTransfer> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey);

    CbdcP2pTransfer save(CbdcP2pTransfer transfer);

    TransferAggregateRow summarizeTransfers();
}
