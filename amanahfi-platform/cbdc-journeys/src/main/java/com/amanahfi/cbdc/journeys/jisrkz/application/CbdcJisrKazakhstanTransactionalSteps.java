package com.amanahfi.cbdc.journeys.jisrkz.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanControlState;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanSettlement;
import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanSettlementRepository;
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
 * Single-domain BIAN transactional state machine for Jisr Kazakhstan (NBK lead participant) settlements.
 * Every Control Record state transition (INITIATED, BOOKED, SETTLED, REVERSED) commits in its own local
 * READ_COMMITTED transaction with rollbackFor = CbdcJisrKazakhstanBusinessException.class, pessimistic wallet
 * locking on ledger writes, and zero remote network calls while holding DB locks.
 */
@Component
public class CbdcJisrKazakhstanTransactionalSteps {

    public static final String TOPIC_JISR_KZ_SETTLED = "cbdc.jisr.kz.settled.v1";
    public static final String TOPIC_JISR_KZ_HELD = "cbdc.jisr.kz.held.v1";
    public static final String TOPIC_JISR_KZ_REVERSED = "cbdc.jisr.kz.reversed.v1";
    private static final String CE_SPECVERSION = "1.0";
    private static final String CE_SOURCE = "/amanahfi/cbdc/journeys";

    private final CbdcJisrKazakhstanSettlementRepository settlementRepository;
    private final CbdcLedgerWalletRepository walletRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CbdcJisrKazakhstanTransactionalSteps(
            CbdcJisrKazakhstanSettlementRepository settlementRepository,
            CbdcLedgerWalletRepository walletRepository,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.settlementRepository = settlementRepository;
        this.walletRepository = walletRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<CbdcJisrKazakhstanSettlement> findExistingByIdempotencyKey(
            String corridorId,
            String idempotencyKey
    ) {
        return settlementRepository.findByCorridorAndIdempotencyKey(corridorId, idempotencyKey);
    }

    @Transactional(readOnly = true)
    public CbdcJisrKazakhstanSettlement getRequiredById(String settlementId)
            throws CbdcJisrKazakhstanBusinessException {
        return settlementRepository.findById(settlementId)
                .orElseThrow(() -> new CbdcJisrKazakhstanBusinessException(
                        404,
                        "jisr_kz_settlement_not_found",
                        "Jisr Kazakhstan settlement not found: " + settlementId
                ));
    }

    @Transactional(readOnly = true)
    public List<CbdcJisrKazakhstanSettlement> listPageByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        return settlementRepository.findPageByCorridor(corridorId, cursorCreatedAt, cursorSettlementId, limit);
    }

    /**
     * Step 1 (BIAN Initiate): Validates wallet existence/active state and commits the Control Record in INITIATED state.
     * When {@code holdForReview} is true, also writes a CloudEvents hold notification to the transactional outbox.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcJisrKazakhstanBusinessException.class
    )
    public CbdcJisrKazakhstanSettlement createInitiatedControlRecord(
            CbdcJisrKazakhstanSettlement initial,
            boolean holdForReview
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcLedgerWallet wallet = walletRepository.findById(initial.sourceWalletId())
                .orElseThrow(() -> new CbdcJisrKazakhstanBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found: " + initial.sourceWalletId()
                ));
        if (wallet.isFrozen()) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "wallet_frozen",
                    "Source wallet is frozen: " + initial.sourceWalletId()
            );
        }
        if (wallet.getBalanceMinor().compareTo(initial.sourceAmountMinor()) < 0) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance on wallet: " + initial.sourceWalletId()
            );
        }

        CbdcJisrKazakhstanSettlement saved = settlementRepository.save(initial);
        if (holdForReview) {
            publishOutboxEvent(
                    saved.eventId(),
                    TOPIC_JISR_KZ_HELD,
                    "CbdcJisrKazakhstanSettlementHeldEvent",
                    saved
            );
        }
        return saved;
    }

    /**
     * Step 2 (BIAN Execute - Book): Transitions INITIATED -> BOOKED in its own committed READ_COMMITTED transaction,
     * acquiring PESSIMISTIC_WRITE on the source wallet, debiting AED funds, and recording JISR_KZ_DEBIT on the ledger.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcJisrKazakhstanBusinessException.class
    )
    public CbdcJisrKazakhstanSettlement bookSettlement(
            String settlementId,
            String reviewerSubject,
            String auditId
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcJisrKazakhstanSettlement current = getRequiredById(settlementId);
        current.controlState().assertTransitionTo(CbdcJisrKazakhstanControlState.BOOKED);

        CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.sourceWalletId())
                .orElseThrow(() -> new CbdcJisrKazakhstanBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found: " + current.sourceWalletId()
                ));
        try {
            wallet.debitForTransfer(current.sourceAmountMinor(), false);
        } catch (CbdcJourneyDeniedException denied) {
            throw new CbdcJisrKazakhstanBusinessException(
                    denied.httpStatus(),
                    denied.code(),
                    denied.getMessage()
            );
        }
        walletRepository.save(wallet);

        Instant now = Instant.now(clock);
        settlementRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                "led-jisrkz-dr-" + UUID.randomUUID(),
                current.executionId(),
                CbdcLedgerEntry.EntryType.JISR_KZ_DEBIT,
                wallet.getWalletId(),
                wallet.getLinkedDepositAccountId(),
                current.sourceAmountMinor(),
                current.sourceCurrency(),
                wallet.getBalanceMinor(),
                current.traceparent(),
                now,
                current.settlementId()
        ));

        CbdcJisrKazakhstanSettlement booked = (reviewerSubject == null || reviewerSubject.isBlank())
                ? current.withBooked(auditId, now)
                : current.withComplianceApprovedAndBooked(reviewerSubject, now, auditId);
        return settlementRepository.save(booked);
    }

    /**
     * Step 3 (BIAN Execute - Settle): Transitions BOOKED -> SETTLED after off-transaction Jisr NBK gateway confirmation,
     * writing the CloudEvents settlement confirmation to the transactional outbox in the same local transaction.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcJisrKazakhstanBusinessException.class
    )
    public CbdcJisrKazakhstanSettlement markSettled(
            String settlementId,
            String gatewayRef,
            String auditId
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcJisrKazakhstanSettlement current = getRequiredById(settlementId);
        current.controlState().assertTransitionTo(CbdcJisrKazakhstanControlState.SETTLED);

        Instant now = Instant.now(clock);
        String eventId = UUID.randomUUID().toString();
        CbdcJisrKazakhstanSettlement settled = current.withSettled(gatewayRef, auditId, eventId, now);
        CbdcJisrKazakhstanSettlement saved = settlementRepository.save(settled);
        publishOutboxEvent(
                eventId,
                TOPIC_JISR_KZ_SETTLED,
                "CbdcJisrKazakhstanSettlementSettledEvent",
                saved
        );
        return saved;
    }

    /**
     * Compensating transaction (BIAN Control - Reverse):
     * - If in INITIATED (rejected at HITL review before booking): transitions INITIATED -> REVERSED with zero balance movement.
     * - If in BOOKED or SETTLED (gateway failure or post-settlement reversal): refunds AED back to the source wallet under
     *   PESSIMISTIC_WRITE, records JISR_KZ_REVERSAL_CREDIT, transitions to REVERSED, and writes outbox event.
     * Idempotent: if already REVERSED, returns existing record without double-refunding.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcJisrKazakhstanBusinessException.class
    )
    public CbdcJisrKazakhstanSettlement compensateOrRejectToReversed(
            String settlementId,
            String actorSubject,
            String reason,
            String auditId
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcJisrKazakhstanSettlement current = getRequiredById(settlementId);
        if (current.controlState() == CbdcJisrKazakhstanControlState.REVERSED) {
            return current;
        }
        boolean refundRequired = current.controlState() == CbdcJisrKazakhstanControlState.BOOKED
                || current.controlState() == CbdcJisrKazakhstanControlState.SETTLED;
        current.controlState().assertTransitionTo(CbdcJisrKazakhstanControlState.REVERSED);

        Instant now = Instant.now(clock);
        if (refundRequired) {
            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.sourceWalletId())
                    .orElseThrow(() -> new CbdcJisrKazakhstanBusinessException(
                            404,
                            "wallet_not_found",
                            "Source wallet not found for compensation: " + current.sourceWalletId()
                    ));
            BigInteger unlimitedCap = wallet.getBalanceMinor().add(current.sourceAmountMinor());
            wallet.fundWithReverseWaterfall(current.sourceAmountMinor(), unlimitedCap);
            walletRepository.save(wallet);

            settlementRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-jisrkz-cr-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.JISR_KZ_REVERSAL_CREDIT,
                    wallet.getWalletId(),
                    wallet.getLinkedDepositAccountId(),
                    current.sourceAmountMinor(),
                    current.sourceCurrency(),
                    wallet.getBalanceMinor(),
                    current.traceparent(),
                    now,
                    current.settlementId()
            ));
        }

        String eventId = UUID.randomUUID().toString();
        CbdcJisrKazakhstanSettlement reversed = current.withReversed(actorSubject, reason, auditId, eventId, now);
        CbdcJisrKazakhstanSettlement saved = settlementRepository.save(reversed);
        publishOutboxEvent(
                eventId,
                TOPIC_JISR_KZ_REVERSED,
                "CbdcJisrKazakhstanSettlementReversedEvent",
                saved
        );
        return saved;
    }

    private void publishOutboxEvent(
            String eventId,
            String topic,
            String ceType,
            CbdcJisrKazakhstanSettlement settlement
    ) throws CbdcJisrKazakhstanBusinessException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("journeyCode", "JISR-KZ");
        payload.put("settlementId", settlement.settlementId());
        payload.put("executionId", settlement.executionId());
        payload.put("corridorId", settlement.corridorId());
        payload.put("leadParticipantCbCode", settlement.leadParticipantCbCode());
        payload.put("participantBankCode", settlement.participantBankCode());
        payload.put("sourceWalletId", settlement.sourceWalletId());
        payload.put("counterpartyWalletRef", settlement.counterpartyWalletRef());
        payload.put("sourceAmountMinor", settlement.sourceAmountMinor().toString());
        payload.put("sourceCurrency", settlement.sourceCurrency());
        payload.put("targetAmountMinor", settlement.targetAmountMinor().toString());
        payload.put("targetCurrency", settlement.targetCurrency());
        payload.put("fxRateBps", settlement.fxRateBps());
        payload.put("governanceStatus", settlement.governanceStatus());
        payload.put("controlState", settlement.controlState().name());
        payload.put("dryRun", settlement.dryRun());
        payload.put("occurredAt", Instant.now(clock).toString());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new CbdcJisrKazakhstanBusinessException(
                    500,
                    "jisr_kz_outbox_serialization_error",
                    "Failed to serialize Jisr Kazakhstan outbox event"
            );
        }

        settlementRepository.insertOutboxAppendOnly(new CbdcOutboxEvent(
                eventId,
                topic,
                ceType,
                CE_SPECVERSION,
                CE_SOURCE,
                Instant.now(clock),
                settlement.traceparent(),
                settlement.settlementId(),
                payloadJson,
                CbdcOutboxEvent.DeliveryStatus.PENDING
        ));
    }
}
