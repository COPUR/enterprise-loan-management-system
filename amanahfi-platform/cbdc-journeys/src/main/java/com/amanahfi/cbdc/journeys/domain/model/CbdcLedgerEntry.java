package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcLedgerEntry(
        String entryId,
        String executionId,
        EntryType entryType,
        String walletId,
        String depositAccountId,
        BigInteger amountMinor,
        String currency,
        BigInteger balanceAfterMinor,
        String traceparent,
        Instant occurredAt
) {
    public enum EntryType {
        DEPOSIT_DEBIT,
        CBDC_WALLET_CREDIT
    }
}
