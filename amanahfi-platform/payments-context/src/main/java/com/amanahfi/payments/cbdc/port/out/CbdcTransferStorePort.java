package com.amanahfi.payments.cbdc.port.out;

import com.amanahfi.payments.cbdc.domain.CbdcTransfer;

import java.util.Optional;

public interface CbdcTransferStorePort {

    CbdcTransfer saveAndFlush(CbdcTransfer transfer);

    Optional<CbdcTransfer> findByIdOrIdempotencyKey(String identifier);
}
