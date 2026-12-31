package com.amanahfi.cbdc.journeys.rtgs.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsControlState;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;
import com.amanahfi.cbdc.journeys.rtgs.domain.port.out.CbdcMontranRtgsInstructionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Single-domain BIAN transactional state machine for CBUAE Montran RTGS DD-01 mint/burn & liquidity operations.
 * Every state transition (INITIATED, BOOKED, SETTLED, REVERSED) executes in its own local READ_COMMITTED
 * transaction with rollbackFor = CbdcRtgsBusinessException.class and PESSIMISTIC_WRITE wallet locking:
 * - BURN_REDEMPTION / HIGH_VALUE_LIQUIDITY_TRANSFER debit CBDC at BOOKED and refund on REVERSED compensation.
 * - MINT_ISSUANCE verifies wallet state at BOOKED and mints/credits CBDC only upon RTGS confirmation at SETTLED.
 */
@Component
public class CbdcMontranRtgsTransactionalSteps {

    public static final String TOPIC_RTGS_SETTLED = "cbdc.rtgs.montran.settled.v1";
    public static final String TOPIC_RTGS_HELD = "cbdc.rtgs.montran.held.v1";
    public static final String TOPIC_RTGS_REVERSED = "cbdc.rtgs.montran.reversed.v1";
    private static final String CE_SPECVERSION = "1.0";
    private static final String CE_SOURCE = "/amanahfi/cbdc/journeys";

    private final CbdcMontranRtgsInstructionRepository instructionRepository;
    private final CbdcLedgerWalletRepository walletRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CbdcMontranRtgsTransactionalSteps(
            CbdcMontranRtgsInstructionRepository instructionRepository,
            CbdcLedgerWalletRepository walletRepository,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.instructionRepository = instructionRepository;
        this.walletRepository = walletRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<CbdcRtgsInstruction> findExistingByIdempotencyKey(
            String platformCode,
            String idempotencyKey
    ) {
        return instructionRepository.findByPlatformAndIdempotencyKey(platformCode, idempotencyKey);
    }

    @Transactional(readOnly = true)
    public CbdcRtgsInstruction getRequiredById(String instructionId) throws CbdcRtgsBusinessException {
        return instructionRepository.findById(instructionId)
                .orElseThrow(() -> new CbdcRtgsBusinessException(
                        404,
                        "rtgs_instruction_not_found",
                        "Montran RTGS instruction not found: " + instructionId
                ));
    }

    @Transactional(readOnly = true)
    public List<CbdcRtgsInstruction> listPageByPlatform(
            String platformCode,
            Instant cursorCreatedAt,
            String cursorInstructionId,
            int limit
    ) {
        return instructionRepository.findPageByPlatform(platformCode, cursorCreatedAt, cursorInstructionId, limit);
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcRtgsBusinessException.class
    )
    public CbdcRtgsInstruction createInitiatedControlRecord(
            CbdcRtgsInstruction initial,
            boolean holdForDualControl
    ) throws CbdcRtgsBusinessException {
        CbdcLedgerWallet wallet = walletRepository.findById(initial.cbdcWalletId())
                .orElseThrow(() -> new CbdcRtgsBusinessException(
                        404,
                        "wallet_not_found",
                        "Wholesale CBDC wallet not found: " + initial.cbdcWalletId()
                ));
        if (wallet.isFrozen()) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "wallet_frozen",
                    "Wholesale CBDC wallet is frozen: " + initial.cbdcWalletId()
            );
        }
        if (initial.operationType().debitsCbdcWalletBeforeDispatch()
                && wallet.getBalanceMinor().compareTo(initial.amountMinor()) < 0) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance for RTGS redemption/liquidity transfer: " + initial.cbdcWalletId()
            );
        }

        CbdcRtgsInstruction saved = instructionRepository.save(initial);
        if (holdForDualControl) {
            publishOutboxEvent(
                    saved.eventId(),
                    TOPIC_RTGS_HELD,
                    "CbdcMontranRtgsInstructionHeldEvent",
                    saved
            );
        }
        return saved;
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcRtgsBusinessException.class
    )
    public CbdcRtgsInstruction bookInstruction(
            String instructionId,
            String checkerSubject,
            String auditId
    ) throws CbdcRtgsBusinessException {
        CbdcRtgsInstruction current = getRequiredById(instructionId);
        current.controlState().assertTransitionTo(CbdcRtgsControlState.BOOKED);

        CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.cbdcWalletId())
                .orElseThrow(() -> new CbdcRtgsBusinessException(
                        404,
                        "wallet_not_found",
                        "Wholesale CBDC wallet not found: " + current.cbdcWalletId()
                ));
        if (wallet.isFrozen()) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "wallet_frozen",
                    "Wholesale CBDC wallet is frozen: " + current.cbdcWalletId()
            );
        }

        Instant now = Instant.now(clock);
        if (current.operationType().debitsCbdcWalletBeforeDispatch()) {
            try {
                wallet.debitForTransfer(current.amountMinor(), false);
            } catch (CbdcJourneyDeniedException denied) {
                throw new CbdcRtgsBusinessException(
                        denied.httpStatus(),
                        denied.code(),
                        denied.getMessage()
                );
            }
            walletRepository.save(wallet);

            instructionRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-rtgs-burn-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.RTGS_BURN_DEBIT,
                    wallet.getWalletId(),
                    wallet.getLinkedDepositAccountId(),
                    current.amountMinor(),
                    current.currency(),
                    wallet.getBalanceMinor(),
                    current.traceparent(),
                    now,
                    current.instructionId()
            ));
        }

        CbdcRtgsInstruction booked = (checkerSubject == null || checkerSubject.isBlank())
                ? current.withBooked(auditId, now)
                : current.withDualControlApprovedAndBooked(checkerSubject, now, auditId);
        return instructionRepository.save(booked);
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcRtgsBusinessException.class
    )
    public CbdcRtgsInstruction markSettled(
            String instructionId,
            String montranUetr,
            String iso20022MessageType,
            String auditId
    ) throws CbdcRtgsBusinessException {
        CbdcRtgsInstruction current = getRequiredById(instructionId);
        current.controlState().assertTransitionTo(CbdcRtgsControlState.SETTLED);

        Instant now = Instant.now(clock);
        if (current.operationType().creditsCbdcWalletOnSettlement()) {
            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.cbdcWalletId())
                    .orElseThrow(() -> new CbdcRtgsBusinessException(
                            404,
                            "wallet_not_found",
                            "Wholesale CBDC wallet not found for mint settlement: " + current.cbdcWalletId()
                    ));
            BigInteger wholesaleCap = wallet.getBalanceMinor().add(current.amountMinor());
            wallet.fundWithReverseWaterfall(current.amountMinor(), wholesaleCap);
            walletRepository.save(wallet);

            instructionRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-rtgs-mint-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.RTGS_MINT_CREDIT,
                    wallet.getWalletId(),
                    wallet.getLinkedDepositAccountId(),
                    current.amountMinor(),
                    current.currency(),
                    wallet.getBalanceMinor(),
                    current.traceparent(),
                    now,
                    current.instructionId()
            ));
        }

        String eventId = UUID.randomUUID().toString();
        CbdcRtgsInstruction settled = current.withSettled(montranUetr, iso20022MessageType, auditId, eventId, now);
        CbdcRtgsInstruction saved = instructionRepository.save(settled);
        publishOutboxEvent(
                eventId,
                TOPIC_RTGS_SETTLED,
                "CbdcMontranRtgsInstructionSettledEvent",
                saved
        );
        return saved;
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcRtgsBusinessException.class
    )
    public CbdcRtgsInstruction compensateOrRejectToReversed(
            String instructionId,
            String actorSubject,
            String reason,
            String auditId
    ) throws CbdcRtgsBusinessException {
        CbdcRtgsInstruction current = getRequiredById(instructionId);
        if (current.controlState() == CbdcRtgsControlState.REVERSED) {
            return current;
        }
        boolean refundBurnDebit = current.operationType().debitsCbdcWalletBeforeDispatch()
                && (current.controlState() == CbdcRtgsControlState.BOOKED
                || current.controlState() == CbdcRtgsControlState.SETTLED);
        current.controlState().assertTransitionTo(CbdcRtgsControlState.REVERSED);

        Instant now = Instant.now(clock);
        if (refundBurnDebit) {
            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.cbdcWalletId())
                    .orElseThrow(() -> new CbdcRtgsBusinessException(
                            404,
                            "wallet_not_found",
                            "Wholesale CBDC wallet not found for RTGS compensation: " + current.cbdcWalletId()
                    ));
            BigInteger unlimitedCap = wallet.getBalanceMinor().add(current.amountMinor());
            wallet.fundWithReverseWaterfall(current.amountMinor(), unlimitedCap);
            walletRepository.save(wallet);

            instructionRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-rtgs-rev-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.RTGS_REVERSAL_CREDIT,
                    wallet.getWalletId(),
                    wallet.getLinkedDepositAccountId(),
                    current.amountMinor(),
                    current.currency(),
                    wallet.getBalanceMinor(),
                    current.traceparent(),
                    now,
                    current.instructionId()
            ));
        }

        String eventId = UUID.randomUUID().toString();
        CbdcRtgsInstruction reversed = current.withReversed(actorSubject, reason, auditId, eventId, now);
        CbdcRtgsInstruction saved = instructionRepository.save(reversed);
        publishOutboxEvent(
                eventId,
                TOPIC_RTGS_REVERSED,
                "CbdcMontranRtgsInstructionReversedEvent",
                saved
        );
        return saved;
    }

    private void publishOutboxEvent(
            String eventId,
            String topic,
            String ceType,
            CbdcRtgsInstruction instruction
    ) throws CbdcRtgsBusinessException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("journeyCode", "MONTRAN-RTGS");
        payload.put("instructionId", instruction.instructionId());
        payload.put("executionId", instruction.executionId());
        payload.put("platformCode", instruction.platformCode());
        payload.put("operationType", instruction.operationType().name());
        payload.put("lfiBicCode", instruction.lfiBicCode());
        payload.put("cbdcWalletId", instruction.cbdcWalletId());
        payload.put("rtgsReserveAccountRef", instruction.rtgsReserveAccountRef());
        payload.put("amountMinor", instruction.amountMinor().toString());
        payload.put("currency", instruction.currency());
        payload.put("readinessStatus", instruction.readinessStatus());
        payload.put("controlState", instruction.controlState().name());
        payload.put("iso20022MessageType", instruction.iso20022MessageType());
        payload.put("dryRun", instruction.dryRun());
        payload.put("occurredAt", Instant.now(clock).toString());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new CbdcRtgsBusinessException(
                    500,
                    "rtgs_outbox_serialization_error",
                    "Failed to serialize Montran RTGS outbox event"
            );
        }

        instructionRepository.insertOutboxAppendOnly(new CbdcOutboxEvent(
                eventId,
                topic,
                ceType,
                CE_SPECVERSION,
                CE_SOURCE,
                Instant.now(clock),
                instruction.traceparent(),
                instruction.instructionId(),
                payloadJson,
                CbdcOutboxEvent.DeliveryStatus.PENDING
        ));
    }
}
