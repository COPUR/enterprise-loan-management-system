package com.amanahfi.cbdc.journeys.indiabridge.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeControlState;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;
import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeSettlementRepository;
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
 * Single-domain BIAN transactional state machine for UAE-India bilateral CBDC bridge PoC settlements.
 * Every Control Record state transition (INITIATED, BOOKED, SETTLED, REVERSED) commits in its own local
 * READ_COMMITTED transaction with rollbackFor = CbdcIndiaBridgeBusinessException.class, PESSIMISTIC_WRITE
 * locking on ledger writes, and zero remote network calls inside an open transaction.
 */
@Component
public class CbdcIndiaBridgeTransactionalSteps {

    public static final String TOPIC_INDIA_BRIDGE_SETTLED = "cbdc.india.bridge.settled.v1";
    public static final String TOPIC_INDIA_BRIDGE_HELD = "cbdc.india.bridge.held.v1";
    public static final String TOPIC_INDIA_BRIDGE_REVERSED = "cbdc.india.bridge.reversed.v1";
    private static final String CE_SPECVERSION = "1.0";
    private static final String CE_SOURCE = "/amanahfi/cbdc/journeys";

    private final CbdcIndiaBridgeSettlementRepository settlementRepository;
    private final CbdcLedgerWalletRepository walletRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CbdcIndiaBridgeTransactionalSteps(
            CbdcIndiaBridgeSettlementRepository settlementRepository,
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
    public Optional<CbdcIndiaBridgeSettlement> findExistingByIdempotencyKey(
            String corridorId,
            String idempotencyKey
    ) {
        return settlementRepository.findByCorridorAndIdempotencyKey(corridorId, idempotencyKey);
    }

    @Transactional(readOnly = true)
    public CbdcIndiaBridgeSettlement getRequiredById(String settlementId)
            throws CbdcIndiaBridgeBusinessException {
        return settlementRepository.findById(settlementId)
                .orElseThrow(() -> new CbdcIndiaBridgeBusinessException(
                        404,
                        "india_bridge_settlement_not_found",
                        "UAE-India CBDC bridge settlement not found: " + settlementId
                ));
    }

    @Transactional(readOnly = true)
    public List<CbdcIndiaBridgeSettlement> listPageByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        return settlementRepository.findPageByCorridor(corridorId, cursorCreatedAt, cursorSettlementId, limit);
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcIndiaBridgeBusinessException.class
    )
    public CbdcIndiaBridgeSettlement createInitiatedControlRecord(
            CbdcIndiaBridgeSettlement initial,
            boolean holdForReview
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcLedgerWallet wallet = walletRepository.findById(initial.sourceWalletId())
                .orElseThrow(() -> new CbdcIndiaBridgeBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found: " + initial.sourceWalletId()
                ));
        if (wallet.isFrozen()) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "wallet_frozen",
                    "Source wallet is frozen: " + initial.sourceWalletId()
            );
        }
        if (wallet.getBalanceMinor().compareTo(initial.sourceAmountMinor()) < 0) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance on wallet: " + initial.sourceWalletId()
            );
        }

        CbdcIndiaBridgeSettlement saved = settlementRepository.save(initial);
        if (holdForReview) {
            publishOutboxEvent(
                    saved.eventId(),
                    TOPIC_INDIA_BRIDGE_HELD,
                    "CbdcIndiaBridgeSettlementHeldEvent",
                    saved
            );
        }
        return saved;
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcIndiaBridgeBusinessException.class
    )
    public CbdcIndiaBridgeSettlement bookSettlement(
            String settlementId,
            String reviewerSubject,
            String auditId
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcIndiaBridgeSettlement current = getRequiredById(settlementId);
        current.controlState().assertTransitionTo(CbdcIndiaBridgeControlState.BOOKED);

        CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.sourceWalletId())
                .orElseThrow(() -> new CbdcIndiaBridgeBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found: " + current.sourceWalletId()
                ));
        try {
            wallet.debitForTransfer(current.sourceAmountMinor(), false);
        } catch (CbdcJourneyDeniedException denied) {
            throw new CbdcIndiaBridgeBusinessException(
                    denied.httpStatus(),
                    denied.code(),
                    denied.getMessage()
            );
        }
        walletRepository.save(wallet);

        Instant now = Instant.now(clock);
        settlementRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                "led-indiabridge-dr-" + UUID.randomUUID(),
                current.executionId(),
                CbdcLedgerEntry.EntryType.INDIA_BRIDGE_DEBIT,
                wallet.getWalletId(),
                wallet.getLinkedDepositAccountId(),
                current.sourceAmountMinor(),
                current.sourceCurrency(),
                wallet.getBalanceMinor(),
                current.traceparent(),
                now,
                current.settlementId()
        ));

        CbdcIndiaBridgeSettlement booked = (reviewerSubject == null || reviewerSubject.isBlank())
                ? current.withBooked(auditId, now)
                : current.withComplianceApprovedAndBooked(reviewerSubject, now, auditId);
        return settlementRepository.save(booked);
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcIndiaBridgeBusinessException.class
    )
    public CbdcIndiaBridgeSettlement markSettled(
            String settlementId,
            String rbiBridgeRef,
            String auditId
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcIndiaBridgeSettlement current = getRequiredById(settlementId);
        current.controlState().assertTransitionTo(CbdcIndiaBridgeControlState.SETTLED);

        Instant now = Instant.now(clock);
        String eventId = UUID.randomUUID().toString();
        CbdcIndiaBridgeSettlement settled = current.withSettled(rbiBridgeRef, auditId, eventId, now);
        CbdcIndiaBridgeSettlement saved = settlementRepository.save(settled);
        publishOutboxEvent(
                eventId,
                TOPIC_INDIA_BRIDGE_SETTLED,
                "CbdcIndiaBridgeSettlementSettledEvent",
                saved
        );
        return saved;
    }

    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcIndiaBridgeBusinessException.class
    )
    public CbdcIndiaBridgeSettlement compensateOrRejectToReversed(
            String settlementId,
            String actorSubject,
            String reason,
            String auditId
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcIndiaBridgeSettlement current = getRequiredById(settlementId);
        if (current.controlState() == CbdcIndiaBridgeControlState.REVERSED) {
            return current;
        }
        boolean refundRequired = current.controlState() == CbdcIndiaBridgeControlState.BOOKED
                || current.controlState() == CbdcIndiaBridgeControlState.SETTLED;
        current.controlState().assertTransitionTo(CbdcIndiaBridgeControlState.REVERSED);

        Instant now = Instant.now(clock);
        if (refundRequired) {
            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.sourceWalletId())
                    .orElseThrow(() -> new CbdcIndiaBridgeBusinessException(
                            404,
                            "wallet_not_found",
                            "Source wallet not found for compensation: " + current.sourceWalletId()
                    ));
            BigInteger unlimitedCap = wallet.getBalanceMinor().add(current.sourceAmountMinor());
            wallet.fundWithReverseWaterfall(current.sourceAmountMinor(), unlimitedCap);
            walletRepository.save(wallet);

            settlementRepository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-indiabridge-cr-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.INDIA_BRIDGE_REVERSAL_CREDIT,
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
        CbdcIndiaBridgeSettlement reversed = current.withReversed(actorSubject, reason, auditId, eventId, now);
        CbdcIndiaBridgeSettlement saved = settlementRepository.save(reversed);
        publishOutboxEvent(
                eventId,
                TOPIC_INDIA_BRIDGE_REVERSED,
                "CbdcIndiaBridgeSettlementReversedEvent",
                saved
        );
        return saved;
    }

    private void publishOutboxEvent(
            String eventId,
            String topic,
            String ceType,
            CbdcIndiaBridgeSettlement settlement
    ) throws CbdcIndiaBridgeBusinessException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("journeyCode", "INDIA-BRIDGE");
        payload.put("settlementId", settlement.settlementId());
        payload.put("executionId", settlement.executionId());
        payload.put("corridorId", settlement.corridorId());
        payload.put("partnerCentralBankCode", settlement.partnerCentralBankCode());
        payload.put("participantBankCode", settlement.participantBankCode());
        payload.put("sourceWalletId", settlement.sourceWalletId());
        payload.put("counterpartyDigitalRupeeRef", settlement.counterpartyDigitalRupeeRef());
        payload.put("sourceAmountMinor", settlement.sourceAmountMinor().toString());
        payload.put("sourceCurrency", settlement.sourceCurrency());
        payload.put("quoteId", settlement.quoteId());
        payload.put("targetAmountMinor", settlement.targetAmountMinor().toString());
        payload.put("targetCurrency", settlement.targetCurrency());
        payload.put("fxRateBps", settlement.fxRateBps());
        payload.put("complianceScreeningStatus", settlement.complianceScreeningStatus());
        payload.put("pocStatus", settlement.pocStatus());
        payload.put("controlState", settlement.controlState().name());
        payload.put("dryRun", settlement.dryRun());
        payload.put("occurredAt", Instant.now(clock).toString());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new CbdcIndiaBridgeBusinessException(
                    500,
                    "india_bridge_outbox_serialization_error",
                    "Failed to serialize UAE-India CBDC bridge outbox event"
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
