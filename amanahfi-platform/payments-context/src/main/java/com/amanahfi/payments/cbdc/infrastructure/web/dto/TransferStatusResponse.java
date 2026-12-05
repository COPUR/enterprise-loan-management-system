package com.amanahfi.payments.cbdc.infrastructure.web.dto;

import com.amanahfi.payments.cbdc.domain.CbdcMoneyFormat;
import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = false)
public record TransferStatusResponse(
    String transferId,
    String idempotencyKey,
    String fromWalletId,
    String toWalletId,
    String amount,
    long amountMinor,
    String currency,
    String status,
    Instant createdAt
) {

    public static TransferStatusResponse fromDomain(CbdcTransfer transfer) {
        return new TransferStatusResponse(
            transfer.transferId(),
            transfer.idempotencyKey(),
            transfer.fromWalletId(),
            transfer.toWalletId(),
            CbdcMoneyFormat.formatMinorUnits(transfer.amountMinor()),
            transfer.amountMinor().longValueExact(),
            transfer.currency(),
            transfer.status().name(),
            transfer.createdAt()
        );
    }
}
