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
        MERCHANT_QR_DEBIT,
        MERCHANT_QR_CREDIT,
        OFFLINE_PROVISION_DEBIT,
        OFFLINE_RECONCILE_DEBIT,
        OFFLINE_RECONCILE_CREDIT,
        ESCROW_LOCK_DEBIT,
        ESCROW_RELEASE_CREDIT,
        ESCROW_REFUND_CREDIT,
        G2P_PAYROLL_DEBIT,
        G2P_PAYROLL_CREDIT,
        MBRIDGE_PVP_DEBIT,
        TOK_DEP_MINT_DEBIT,
        TOK_DEP_REDEEM_CREDIT,
        DVP_CASH_DEBIT,
        DVP_CASH_CREDIT,
        TOURIST_EXIT_DEFUND_DEBIT,
        CEBM_INTERBANK_DEBIT,
        CEBM_INTERBANK_CREDIT,
        SHARIA_COMPLIANT_DEBIT,
        SHARIA_COMPLIANT_CREDIT
    }
}
