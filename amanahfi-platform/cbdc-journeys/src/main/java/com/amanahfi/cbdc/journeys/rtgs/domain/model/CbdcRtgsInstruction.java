package com.amanahfi.cbdc.journeys.rtgs.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * BIAN Payment Execution / Liquidity Control Record for a CBUAE Montran RTGS DD-01 mint, burn, or high-value liquidity instruction.
 */
public record CbdcRtgsInstruction(
        String instructionId,
        String executionId,
        String platformCode,
        CbdcRtgsOperationType operationType,
        String lfiBicCode,
        String cbdcWalletId,
        String rtgsReserveAccountRef,
        String currency,
        BigInteger amountMinor,
        String readinessStatus,
        CbdcRtgsControlState controlState,
        boolean dryRun,
        String montranUetr,
        String iso20022MessageType,
        String initiatedBy,
        String holdReason,
        String approverSubject,
        Instant approvedAt,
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
    public CbdcRtgsInstruction withBooked(String newAuditId, Instant newBookedAt) {
        return new CbdcRtgsInstruction(
                instructionId, executionId, platformCode, operationType, lfiBicCode, cbdcWalletId,
                rtgsReserveAccountRef, currency, amountMinor, readinessStatus, CbdcRtgsControlState.BOOKED,
                dryRun, montranUetr, iso20022MessageType, initiatedBy, holdReason, approverSubject, approvedAt,
                idempotencyKey, reqHash, newAuditId, eventId, traceparent, createdAt, newBookedAt, settledAt,
                reversedAt, version
        );
    }

    public CbdcRtgsInstruction withDualControlApprovedAndBooked(
            String checkerSubject,
            Instant reviewedAt,
            String newAuditId
    ) {
        return new CbdcRtgsInstruction(
                instructionId, executionId, platformCode, operationType, lfiBicCode, cbdcWalletId,
                rtgsReserveAccountRef, currency, amountMinor, readinessStatus, CbdcRtgsControlState.BOOKED,
                dryRun, montranUetr, iso20022MessageType, initiatedBy, holdReason, checkerSubject, reviewedAt,
                idempotencyKey, reqHash, newAuditId, eventId, traceparent, createdAt, reviewedAt, settledAt,
                reversedAt, version
        );
    }

    public CbdcRtgsInstruction withSettled(
            String newMontranUetr,
            String newIsoMessageType,
            String newAuditId,
            String newEventId,
            Instant newSettledAt
    ) {
        return new CbdcRtgsInstruction(
                instructionId, executionId, platformCode, operationType, lfiBicCode, cbdcWalletId,
                rtgsReserveAccountRef, currency, amountMinor, readinessStatus, CbdcRtgsControlState.SETTLED,
                dryRun, newMontranUetr, newIsoMessageType, initiatedBy, holdReason, approverSubject, approvedAt,
                idempotencyKey, reqHash, newAuditId, newEventId, traceparent, createdAt, bookedAt, newSettledAt,
                reversedAt, version
        );
    }

    public CbdcRtgsInstruction withReversed(
            String actorSubject,
            String reversalReason,
            String newAuditId,
            String newEventId,
            Instant newReversedAt
    ) {
        return new CbdcRtgsInstruction(
                instructionId, executionId, platformCode, operationType, lfiBicCode, cbdcWalletId,
                rtgsReserveAccountRef, currency, amountMinor, readinessStatus, CbdcRtgsControlState.REVERSED,
                dryRun, montranUetr, iso20022MessageType, initiatedBy, reversalReason, actorSubject, newReversedAt,
                idempotencyKey, reqHash, newAuditId, newEventId, traceparent, createdAt, bookedAt, settledAt,
                newReversedAt, version
        );
    }
}
