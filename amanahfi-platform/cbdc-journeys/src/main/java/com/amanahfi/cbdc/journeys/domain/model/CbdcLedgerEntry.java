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
        Instant occurredAt,
        String transferId
) {
    public CbdcLedgerEntry(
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
        this(entryId, executionId, entryType, walletId, depositAccountId, amountMinor, currency, balanceAfterMinor, traceparent, occurredAt, null);
    }

    public enum EntryType {
        DEPOSIT_DEBIT,
        CBDC_WALLET_CREDIT,
        INCOMING_TRANSFER_CREDIT,
        SWEEP_WALLET_DEBIT,
        SWEEP_DEPOSIT_CREDIT,
        P2P_DEBIT,
        P2P_CREDIT,
        JISR_KZ_DEBIT,
        JISR_KZ_REVERSAL_CREDIT,
        ESCROW_RESERVE_DEBIT,
        ESCROW_SWEEP_BACK_CREDIT,
        INDIA_BRIDGE_DEBIT,
        INDIA_BRIDGE_REVERSAL_CREDIT,
        RTGS_MINT_CREDIT,
        RTGS_BURN_DEBIT,
        RTGS_REVERSAL_CREDIT
    }
}
