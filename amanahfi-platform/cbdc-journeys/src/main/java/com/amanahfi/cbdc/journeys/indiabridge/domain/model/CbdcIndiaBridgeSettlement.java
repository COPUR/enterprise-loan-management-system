package com.amanahfi.cbdc.journeys.indiabridge.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * BIAN Payment Execution Control Record for a UAE-India bilateral CBDC bridge PoC settlement (AED <-> INR).
 */
public record CbdcIndiaBridgeSettlement(
        String settlementId,
        String executionId,
        String corridorId,
        String partnerCentralBankCode,
        String participantBankCode,
        String sourceWalletId,
        String counterpartyDigitalRupeeRef,
        String sourceCurrency,
        String targetCurrency,
        BigInteger sourceAmountMinor,
        String quoteId,
        long fxRateBps,
        BigInteger targetAmountMinor,
        String complianceScreeningStatus,
        String pocStatus,
        CbdcIndiaBridgeControlState controlState,
        boolean dryRun,
        String rbiBridgeRef,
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
    public CbdcIndiaBridgeSettlement withBooked(
            String newAuditId,
            Instant newBookedAt
    ) {
        return new CbdcIndiaBridgeSettlement(
                settlementId, executionId, corridorId, partnerCentralBankCode, participantBankCode,
                sourceWalletId, counterpartyDigitalRupeeRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, quoteId, fxRateBps, targetAmountMinor, complianceScreeningStatus,
                pocStatus, CbdcIndiaBridgeControlState.BOOKED, dryRun, rbiBridgeRef, initiatedBy,
                holdReason, complianceDecidedBy, complianceDecidedAt, idempotencyKey, reqHash,
                newAuditId, eventId, traceparent, createdAt, newBookedAt, settledAt, reversedAt, version
        );
    }

    public CbdcIndiaBridgeSettlement withComplianceApprovedAndBooked(
            String reviewerSubject,
            Instant reviewedAt,
            String newAuditId
    ) {
        return new CbdcIndiaBridgeSettlement(
                settlementId, executionId, corridorId, partnerCentralBankCode, participantBankCode,
                sourceWalletId, counterpartyDigitalRupeeRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, quoteId, fxRateBps, targetAmountMinor, "CLEARED",
                pocStatus, CbdcIndiaBridgeControlState.BOOKED, dryRun, rbiBridgeRef, initiatedBy,
                holdReason, reviewerSubject, reviewedAt, idempotencyKey, reqHash,
                newAuditId, eventId, traceparent, createdAt, reviewedAt, settledAt, reversedAt, version
        );
    }

    public CbdcIndiaBridgeSettlement withSettled(
            String bridgeRef,
            String newAuditId,
            String newEventId,
            Instant newSettledAt
    ) {
        return new CbdcIndiaBridgeSettlement(
                settlementId, executionId, corridorId, partnerCentralBankCode, participantBankCode,
                sourceWalletId, counterpartyDigitalRupeeRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, quoteId, fxRateBps, targetAmountMinor, complianceScreeningStatus,
                pocStatus, CbdcIndiaBridgeControlState.SETTLED, dryRun, bridgeRef, initiatedBy,
                holdReason, complianceDecidedBy, complianceDecidedAt, idempotencyKey, reqHash,
                newAuditId, newEventId, traceparent, createdAt, bookedAt, newSettledAt, reversedAt, version
        );
    }

    public CbdcIndiaBridgeSettlement withReversed(
            String reviewerOrActor,
            String reversalReason,
            String newAuditId,
            String newEventId,
            Instant newReversedAt
    ) {
        return new CbdcIndiaBridgeSettlement(
                settlementId, executionId, corridorId, partnerCentralBankCode, participantBankCode,
                sourceWalletId, counterpartyDigitalRupeeRef, sourceCurrency, targetCurrency,
                sourceAmountMinor, quoteId, fxRateBps, targetAmountMinor, "REJECTED",
                pocStatus, CbdcIndiaBridgeControlState.REVERSED, dryRun, rbiBridgeRef, initiatedBy,
                reversalReason, reviewerOrActor, newReversedAt, idempotencyKey, reqHash,
                newAuditId, newEventId, traceparent, createdAt, bookedAt, settledAt, newReversedAt, version
        );
    }
}
