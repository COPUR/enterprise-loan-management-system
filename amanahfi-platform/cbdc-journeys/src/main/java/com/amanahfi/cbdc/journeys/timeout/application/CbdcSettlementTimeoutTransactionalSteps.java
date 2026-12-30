package com.amanahfi.cbdc.journeys.timeout.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcTierLimitsProperties;
import com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlement;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlementState;
import com.amanahfi.cbdc.journeys.timeout.domain.port.out.CbdcEscrowSettlementRepository;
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
 * Single-domain BIAN transactional state machine for CBDC settlement timeout sweep-back and reconciliation.
 * Every Control Record transition (INITIATED -> BOOKED -> SETTLED / REVERSED) executes in its own committed
 * READ_COMMITTED local transaction with PESSIMISTIC_WRITE wallet locking and rollbackFor on checked exceptions.
 */
@Component
public class CbdcSettlementTimeoutTransactionalSteps {

    public static final String TOPIC_ESCROW_BOOKED = "cbdc.escrow.booked.v1";
    public static final String TOPIC_ESCROW_SETTLED = "cbdc.escrow.settled.v1";
    public static final String TOPIC_ESCROW_SWEPT_BACK = "cbdc.escrow.swept-back.v1";
    private static final String CE_SPECVERSION = "1.0";
    private static final String CE_SOURCE = "/amanahfi/cbdc/journeys";

    private final CbdcEscrowSettlementRepository repository;
    private final CbdcLedgerWalletRepository walletRepository;
    private final CbdcDepositAccountRepository depositAccountRepository;
    private final CbdcTierLimitsProperties tierLimitsProperties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CbdcSettlementTimeoutTransactionalSteps(
            CbdcEscrowSettlementRepository repository,
            CbdcLedgerWalletRepository walletRepository,
            CbdcDepositAccountRepository depositAccountRepository,
            CbdcTierLimitsProperties tierLimitsProperties,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.repository = repository;
        this.walletRepository = walletRepository;
        this.depositAccountRepository = depositAccountRepository;
        this.tierLimitsProperties = tierLimitsProperties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<CbdcEscrowSettlement> findByWalletAndIdempotencyKey(
            String walletId,
            String idempotencyKey
    ) {
        return repository.findBySourceWalletAndIdempotencyKey(walletId, idempotencyKey);
    }

    @Transactional(readOnly = true)
    public CbdcEscrowSettlement getRequiredById(String settlementId)
            throws CbdcTimeoutSweepBusinessException {
        return repository.findById(settlementId)
                .orElseThrow(() -> new CbdcTimeoutSweepBusinessException(
                        404,
                        "escrow_settlement_not_found",
                        "CBDC escrow settlement not found: " + settlementId
                ));
    }

    @Transactional(readOnly = true)
    public List<CbdcEscrowSettlement> findExpiredBooked(Instant now, int limit) {
        return repository.findExpiredBooked(now, limit);
    }

    @Transactional(readOnly = true)
    public List<CbdcEscrowSettlement> findRecentPage(
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        return repository.findRecentPage(cursorCreatedAt, cursorSettlementId, limit);
    }

    /**
     * Step 1 (BIAN Initiate): Validates active source wallet and commits Control Record in INITIATED state.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcTimeoutSweepBusinessException.class
    )
    public CbdcEscrowSettlement createInitiatedEscrow(CbdcEscrowSettlement initial)
            throws CbdcTimeoutSweepBusinessException {
        CbdcLedgerWallet wallet = walletRepository.findById(initial.sourceWalletId())
                .orElseThrow(() -> new CbdcTimeoutSweepBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found: " + initial.sourceWalletId()
                ));
        if (wallet.isFrozen()) {
            throw new CbdcTimeoutSweepBusinessException(
                    422,
                    "wallet_frozen",
                    "Source wallet is frozen: " + initial.sourceWalletId()
            );
        }
        if (wallet.getBalanceMinor().compareTo(initial.amountMinor()) < 0) {
            throw new CbdcTimeoutSweepBusinessException(
                    422,
                    "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance for escrow reservation: " + initial.sourceWalletId()
            );
        }
        return repository.save(initial);
    }

    /**
     * Step 2 (BIAN Execute - Book): Transitions INITIATED -> BOOKED in its own committed local transaction,
     * debiting source wallet under PESSIMISTIC_WRITE, recording ESCROW_RESERVE_DEBIT, and publishing booked outbox event.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcTimeoutSweepBusinessException.class
    )
    public CbdcEscrowSettlement bookEscrow(String settlementId, String auditId)
            throws CbdcTimeoutSweepBusinessException {
        CbdcEscrowSettlement current = getRequiredById(settlementId);
        current.controlState().assertTransitionTo(CbdcEscrowSettlementState.BOOKED);

        CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.sourceWalletId())
                .orElseThrow(() -> new CbdcTimeoutSweepBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found: " + current.sourceWalletId()
                ));
        try {
            wallet.debitForTransfer(current.amountMinor(), false);
        } catch (CbdcJourneyDeniedException denied) {
            throw new CbdcTimeoutSweepBusinessException(denied.httpStatus(), denied.code(), denied.getMessage());
        }
        walletRepository.save(wallet);

        Instant now = Instant.now(clock);
        repository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                "led-escrow-dr-" + UUID.randomUUID(),
                current.executionId(),
                CbdcLedgerEntry.EntryType.ESCROW_RESERVE_DEBIT,
                wallet.getWalletId(),
                wallet.getLinkedDepositAccountId(),
                current.amountMinor(),
                current.currency(),
                wallet.getBalanceMinor(),
                current.traceparent(),
                now,
                current.settlementId()
        ));

        String eventId = UUID.randomUUID().toString();
        CbdcEscrowSettlement booked = repository.save(current.withBooked(auditId, eventId, now));
        publishOutboxEvent(eventId, TOPIC_ESCROW_BOOKED, "CbdcEscrowSettlementBookedEvent", booked);
        return booked;
    }

    /**
     * Step 3a (BIAN Execute - Settle): Finalizes a BOOKED escrow before its timeout deadline.
     * Fails closed (409 settlement_timeout_expired) if the timeout deadline has already passed.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcTimeoutSweepBusinessException.class
    )
    public CbdcEscrowSettlement finalizeBookedEscrow(String settlementId, String auditId)
            throws CbdcTimeoutSweepBusinessException {
        CbdcEscrowSettlement current = getRequiredById(settlementId);
        Instant now = Instant.now(clock);
        if (current.isExpiredAt(now)) {
            throw new CbdcTimeoutSweepBusinessException(
                    409,
                    "settlement_timeout_expired",
                    "Escrow settlement has passed its timeout deadline and must be swept back: " + settlementId
            );
        }
        current.controlState().assertTransitionTo(CbdcEscrowSettlementState.SETTLED);

        String eventId = UUID.randomUUID().toString();
        CbdcEscrowSettlement settled = repository.save(current.withSettled(auditId, eventId, now));
        publishOutboxEvent(eventId, TOPIC_ESCROW_SETTLED, "CbdcEscrowSettlementSettledEvent", settled);
        return settled;
    }

    /**
     * Step 3b (BIAN Control - Reverse / Timeout Sweep-Back):
     * Sweeps back an expired BOOKED escrow atomically to the source wallet (and linked deposit via reverse-waterfall
     * if tier holding cap is exceeded), marking the Control Record REVERSED and reconciled=true.
     * Idempotent: if already REVERSED, returns existing record with zero double-credit.
     */
    @Transactional(
            isolation = Isolation.READ_COMMITTED,
            rollbackFor = CbdcTimeoutSweepBusinessException.class
    )
    public SweepBackOutcome sweepBackTimedOutEscrow(
            String settlementId,
            String reason,
            String auditId
    ) throws CbdcTimeoutSweepBusinessException {
        CbdcEscrowSettlement current = getRequiredById(settlementId);
        if (current.controlState() == CbdcEscrowSettlementState.REVERSED) {
            return new SweepBackOutcome(current, true);
        }

        Instant now = Instant.now(clock);
        if (!current.isExpiredAt(now)) {
            throw new CbdcTimeoutSweepBusinessException(
                    409,
                    "settlement_not_timed_out",
                    "Escrow settlement has not reached its timeout deadline yet: " + settlementId
            );
        }
        current.controlState().assertTransitionTo(CbdcEscrowSettlementState.REVERSED);

        CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(current.sourceWalletId())
                .orElseThrow(() -> new CbdcTimeoutSweepBusinessException(
                        404,
                        "wallet_not_found",
                        "Source wallet not found for sweep-back: " + current.sourceWalletId()
                ));

        BigInteger maxHolding = tierLimitsProperties.limitFor(wallet.getTier()).getMaxHoldingMinor();
        BigInteger sweptToDeposit = BigInteger.ZERO;
        BigInteger creditedToWallet = current.amountMinor();

        if (wallet.hasLinkedDepositAccount()) {
            sweptToDeposit = wallet.fundWithReverseWaterfall(current.amountMinor(), maxHolding);
            creditedToWallet = current.amountMinor().subtract(sweptToDeposit);
            if (sweptToDeposit.compareTo(BigInteger.ZERO) > 0) {
                Optional<CbdcDepositAccount> maybeDeposit =
                        depositAccountRepository.findByIdForUpdate(wallet.getLinkedDepositAccountId());
                if (maybeDeposit.isPresent()) {
                    CbdcDepositAccount deposit = maybeDeposit.get();
                    deposit.credit(sweptToDeposit);
                    depositAccountRepository.save(deposit);
                }
            }
        } else {
            BigInteger unlimitedCap = wallet.getBalanceMinor().add(current.amountMinor());
            wallet.fundWithReverseWaterfall(current.amountMinor(), unlimitedCap);
        }
        walletRepository.save(wallet);

        if (creditedToWallet.compareTo(BigInteger.ZERO) > 0) {
            repository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-escrow-sb-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.ESCROW_SWEEP_BACK_CREDIT,
                    wallet.getWalletId(),
                    wallet.getLinkedDepositAccountId(),
                    creditedToWallet,
                    current.currency(),
                    wallet.getBalanceMinor(),
                    current.traceparent(),
                    now,
                    current.settlementId()
            ));
        }
        if (sweptToDeposit.compareTo(BigInteger.ZERO) > 0) {
            repository.insertLedgerEntryAppendOnly(new CbdcLedgerEntry(
                    "led-escrow-dep-" + UUID.randomUUID(),
                    current.executionId(),
                    CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                    wallet.getWalletId(),
                    wallet.getLinkedDepositAccountId(),
                    sweptToDeposit,
                    current.currency(),
                    wallet.getBalanceMinor(),
                    current.traceparent(),
                    now,
                    current.settlementId()
            ));
        }

        String eventId = UUID.randomUUID().toString();
        String effectiveReason = (reason == null || reason.isBlank()) ? "SETTLEMENT_TIMEOUT_EXPIRED" : reason.trim();
        CbdcEscrowSettlement reversed = repository.save(current.withSweptBackReversed(
                creditedToWallet,
                sweptToDeposit,
                effectiveReason,
                auditId,
                eventId,
                now
        ));
        publishOutboxEvent(eventId, TOPIC_ESCROW_SWEPT_BACK, "CbdcEscrowSettlementSweptBackEvent", reversed);
        return new SweepBackOutcome(reversed, false);
    }

    public record SweepBackOutcome(CbdcEscrowSettlement settlement, boolean idempotentReplay) {
    }

    private void publishOutboxEvent(
            String eventId,
            String topic,
            String ceType,
            CbdcEscrowSettlement settlement
    ) throws CbdcTimeoutSweepBusinessException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("journeyCode", "TIMEOUT-SWEEP");
        payload.put("settlementId", settlement.settlementId());
        payload.put("executionId", settlement.executionId());
        payload.put("sourceWalletId", settlement.sourceWalletId());
        payload.put("counterpartyRef", settlement.counterpartyRef());
        payload.put("amountMinor", settlement.amountMinor().toString());
        payload.put("currency", settlement.currency());
        payload.put("controlState", settlement.controlState().name());
        payload.put("sweptToWalletMinor", settlement.sweptToWalletMinor().toString());
        payload.put("sweptToDepositMinor", settlement.sweptToDepositMinor().toString());
        payload.put("reconciled", settlement.reconciled());
        payload.put("occurredAt", Instant.now(clock).toString());

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new CbdcTimeoutSweepBusinessException(
                    500,
                    "escrow_outbox_serialization_error",
                    "Failed to serialize CBDC escrow outbox event"
            );
        }

        repository.insertOutboxAppendOnly(new CbdcOutboxEvent(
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
