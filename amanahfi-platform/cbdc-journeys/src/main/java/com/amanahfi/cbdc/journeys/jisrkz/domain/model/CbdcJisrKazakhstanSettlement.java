package com.amanahfi.cbdc.journeys.jisrkz.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * BIAN Payment Execution Control Record for a Jisr UAE–Kazakhstan (NBK lead participant) multi-CBDC settlement.
 */
public record CbdcJisrKazakhstanSettlement(
        String settlementId,
        String executionId,
        String corridorId,
        String leadParticipantCbCode,
        String participantBankCode,
        String sourceWalletId,
        String counterpartyWalletRef,
        String sourceCurrency,
        String targetCurrency,
        BigInteger sourceAmountMinor,
        long fxRateBps,
        BigInteger targetAmountMinor,
        String governanceStatus,
        CbdcJisrKazakhstanControlState controlState,
        boolean dryRun,
        String jisrGatewayRef,
        String initiatedBy,
        String holdReason,
        String complianceDecidedBy,
        Instant complianceDecidedAt,
        String idempotencyKey,
        String reqHash,
        String auditId,
        String eventId,
        String traceparent,
        Instant createdAt,
        Instant bookedAt,
        Instant settledAt,
        Instant reversedAt,
        Long version
) {
    public CbdcJisrKazakhstanSettlement withBooked(
            String newAuditId,
            Instant newBookedAt
    ) {
        return new CbdcJisrKazakhstanSettlement(
                settlementId, executionId, corridorId, leadParticipantCbCode, participantBankCode,
                sourceWalletId, counterpartyWalletRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, fxRateBps, targetAmountMinor, governanceStatus,
                CbdcJisrKazakhstanControlState.BOOKED, dryRun, jisrGatewayRef, initiatedBy,
                holdReason, complianceDecidedBy, complianceDecidedAt, idempotencyKey, reqHash,
                newAuditId, eventId, traceparent, createdAt, newBookedAt, settledAt, reversedAt, version
        );
    }

    public CbdcJisrKazakhstanSettlement withComplianceApprovedAndBooked(
            String reviewerSubject,
            Instant reviewedAt,
            String newAuditId
    ) {
        return new CbdcJisrKazakhstanSettlement(
                settlementId, executionId, corridorId, leadParticipantCbCode, participantBankCode,
                sourceWalletId, counterpartyWalletRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, fxRateBps, targetAmountMinor, governanceStatus,
                CbdcJisrKazakhstanControlState.BOOKED, dryRun, jisrGatewayRef, initiatedBy,
                holdReason, reviewerSubject, reviewedAt, idempotencyKey, reqHash,
                newAuditId, eventId, traceparent, createdAt, reviewedAt, settledAt, reversedAt, version
        );
    }

    public CbdcJisrKazakhstanSettlement withSettled(
            String gatewayRef,
            String newAuditId,
            String newEventId,
            Instant newSettledAt
    ) {
        return new CbdcJisrKazakhstanSettlement(
                settlementId, executionId, corridorId, leadParticipantCbCode, participantBankCode,
                sourceWalletId, counterpartyWalletRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, fxRateBps, targetAmountMinor, governanceStatus,
                CbdcJisrKazakhstanControlState.SETTLED, dryRun, gatewayRef, initiatedBy,
                holdReason, complianceDecidedBy, complianceDecidedAt, idempotencyKey, reqHash,
                newAuditId, newEventId, traceparent, createdAt, bookedAt, newSettledAt, reversedAt, version
        );
    }

    public CbdcJisrKazakhstanSettlement withReversed(
            String reviewerOrActor,
            String reversalReason,
            String newAuditId,
            String newEventId,
            Instant newReversedAt
    ) {
        return new CbdcJisrKazakhstanSettlement(
                settlementId, executionId, corridorId, leadParticipantCbCode, participantBankCode,
                sourceWalletId, counterpartyWalletRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, fxRateBps, targetAmountMinor, governanceStatus,
                CbdcJisrKazakhstanControlState.REVERSED, dryRun, jisrGatewayRef, initiatedBy,
                reversalReason, reviewerOrActor, newReversedAt, idempotencyKey, reqHash,
                newAuditId, newEventId, traceparent, createdAt, bookedAt, settledAt, newReversedAt, version
        );
    }
}
