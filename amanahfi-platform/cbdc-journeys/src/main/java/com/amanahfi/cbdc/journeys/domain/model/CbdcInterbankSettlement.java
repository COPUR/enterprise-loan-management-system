package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Objects;

/**
 * CB-16: 24/7 interbank settlement in tokenised central bank money (CeBM) across distinct LFI reserve wallets.
 */
public record CbdcInterbankSettlement(
        String settlementId,
        String executionId,
        String senderWalletId,
        String senderLfiCode,
        String receiverWalletId,
        String receiverLfiCode,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        SettlementWindow settlementWindow,
        Status status,
        String idempotencyKey,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant settledAt
) {
    public enum SettlementWindow {
        OFF_HOURS_24X7,
        CONTINUOUS_CEBM,
        RTGS_WINDOW
    }

    public enum Status {
        SETTLED
    }

    public static CbdcInterbankSettlement settleAtomic(
            String settlementId,
            String executionId,
            String senderWalletId,
            String senderLfiCode,
            String receiverWalletId,
            String receiverLfiCode,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            String currency,
            SettlementWindow settlementWindow,
            String idempotencyKey,
            String auditId,
            String eventId,
            String traceparent,
            String reqHash,
            String responseJson,
            Instant settledAt
    ) {
        if (settlementId == null || settlementId.isBlank()
                || senderWalletId == null || senderWalletId.isBlank()
                || receiverWalletId == null || receiverWalletId.isBlank()
                || senderLfiCode == null || senderLfiCode.isBlank()
                || receiverLfiCode == null || receiverLfiCode.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "settlementId, sender/receiver walletId, and LFI codes are required");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Interbank settlement amountMinor must be positive");
        }
        if (senderWalletId.trim().equals(receiverWalletId.trim())) {
            throw new CbdcJourneyDeniedException(422, "same_wallet_not_allowed",
                    "Sender and receiver CeBM wallets must differ");
        }
        if (senderLfiCode.trim().equalsIgnoreCase(receiverLfiCode.trim())) {
            throw new CbdcJourneyDeniedException(422, "same_lfi_interbank_not_allowed",
                    "Interbank CeBM settlement requires two distinct LFIs");
        }
        Objects.requireNonNull(settlementWindow, "settlementWindow is required");
        Objects.requireNonNull(settledAt, "settledAt is required");
        return new CbdcInterbankSettlement(
                settlementId.trim(),
                executionId,
                senderWalletId.trim(),
                senderLfiCode.trim(),
                receiverWalletId.trim(),
                receiverLfiCode.trim(),
                amountMinor,
                sweptToDepositMinor == null ? BigInteger.ZERO : sweptToDepositMinor,
                currency == null ? "AED" : currency.trim().toUpperCase(),
                settlementWindow,
                Status.SETTLED,
                idempotencyKey,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                settledAt
        );
    }
}
