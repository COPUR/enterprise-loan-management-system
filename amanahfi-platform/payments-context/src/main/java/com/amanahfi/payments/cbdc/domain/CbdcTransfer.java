package com.amanahfi.payments.cbdc.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Objects;

public record CbdcTransfer(
    String transferId,
    String idempotencyKey,
    String fromWalletId,
    String toWalletId,
    BigInteger amountMinor,
    String currency,
    CbdcTransferStatus status,
    Instant createdAt
) {

    public CbdcTransfer {
        if (transferId == null || transferId.isBlank()) {
            throw new InvalidCbdcAmountException("transferId must not be blank");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidCbdcAmountException("idempotencyKey must not be blank");
        }
        if (fromWalletId == null || fromWalletId.isBlank() || toWalletId == null || toWalletId.isBlank()) {
            throw new InvalidCbdcAmountException("wallet ids must not be blank");
        }
        if (fromWalletId.equals(toWalletId)) {
            throw new InvalidCbdcAmountException("fromWalletId and toWalletId must differ");
        }
        if (amountMinor == null || amountMinor.signum() <= 0) {
            throw new InvalidCbdcAmountException("amountMinor must be positive");
        }
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }
}
