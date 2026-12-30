package com.amanahfi.cbdc.journeys.timeout.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * BIAN Payment Execution Control Record for a timeout-governed CBDC escrow settlement.
 */
public record CbdcEscrowSettlement(
        String settlementId,
        String executionId,
        String sourceWalletId,
        String counterpartyRef,
        BigInteger amountMinor,
        String currency,
        CbdcEscrowSettlementState controlState,
        BigInteger sweptToWalletMinor,
        BigInteger sweptToDepositMinor,
        boolean reconciled,
        String initiatedBy,
        String reversalReason,
        String idempotencyKey,
        String reqHash,
        String auditId,
        String eventId,
        String traceparent,
        Instant createdAt,
        Instant timeoutAt,
        Instant bookedAt,
        Instant settledAt,
        Instant sweptBackAt,
        Long version
) {
    public boolean isExpiredAt(Instant now) {
        return now != null && timeoutAt != null && now.isAfter(timeoutAt);
    }

    public CbdcEscrowSettlement withBooked(String newAuditId, String newEventId, Instant newBookedAt) {
        return new CbdcEscrowSettlement(
                settlementId, executionId, sourceWalletId, counterpartyRef, amountMinor, currency,
                CbdcEscrowSettlementState.BOOKED, sweptToWalletMinor, sweptToDepositMinor, false,
                initiatedBy, reversalReason, idempotencyKey, reqHash, newAuditId, newEventId, traceparent,
                createdAt, timeoutAt, newBookedAt, settledAt, sweptBackAt, version
        );
    }

    public CbdcEscrowSettlement withSettled(String newAuditId, String newEventId, Instant newSettledAt) {
        return new CbdcEscrowSettlement(
                settlementId, executionId, sourceWalletId, counterpartyRef, amountMinor, currency,
                CbdcEscrowSettlementState.SETTLED, BigInteger.ZERO, BigInteger.ZERO, true,
                initiatedBy, null, idempotencyKey, reqHash, newAuditId, newEventId, traceparent,
                createdAt, timeoutAt, bookedAt, newSettledAt, sweptBackAt, version
        );
    }

    public CbdcEscrowSettlement withSweptBackReversed(
            BigInteger returnedToWalletMinor,
            BigInteger returnedToDepositMinor,
            String reason,
            String newAuditId,
            String newEventId,
            Instant newSweptBackAt
    ) {
        return new CbdcEscrowSettlement(
                settlementId, executionId, sourceWalletId, counterpartyRef, amountMinor, currency,
                CbdcEscrowSettlementState.REVERSED, returnedToWalletMinor, returnedToDepositMinor, true,
                initiatedBy, reason, idempotencyKey, reqHash, newAuditId, newEventId, traceparent,
                createdAt, timeoutAt, bookedAt, settledAt, newSweptBackAt, version
        );
    }
}
