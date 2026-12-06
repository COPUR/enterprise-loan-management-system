package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransfer;

import java.util.Optional;

public interface CbdcIncomingTransferRepository {
    Optional<CbdcIncomingTransfer> findByTransferId(String transferId);

    CbdcIncomingTransfer save(CbdcIncomingTransfer transfer);
}
