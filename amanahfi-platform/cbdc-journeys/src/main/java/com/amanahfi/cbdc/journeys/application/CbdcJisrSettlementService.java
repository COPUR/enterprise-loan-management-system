package com.amanahfi.cbdc.journeys.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrCorridor;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrCorridorGateway;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrSanctionsPort;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrSettlementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcJisrProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class CbdcJisrSettlementService {

    private static final Logger log = LoggerFactory.getLogger(CbdcJisrSettlementService.class);
    public static final String TOPIC_JISR_SETTLED = "cbdc.jisr.settled.v1";
    public static final String TOPIC_JISR_HELD = "cbdc.jisr.held.v1";
    private static final String CE_SPECVERSION = "1.0";
    private static final String CE_SOURCE = "/amanahfi/cbdc/journeys";

    private final CbdcJisrProperties properties;
    private final CbdcJisrSettlementRepository settlementRepository;
    private final CbdcLedgerWalletRepository walletRepository;
    private final CbdcLedgerEntryRepository ledgerEntryRepository;
    private final CbdcAuditDecisionRepository auditDecisionRepository;
    private final CbdcJisrCorridorGateway corridorGateway;
    private final CbdcJisrSanctionsPort sanctionsPort;
    private final CbdcOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CbdcJisrSettlementService(
            CbdcJisrProperties properties,
            CbdcJisrSettlementRepository settlementRepository,
            CbdcLedgerWalletRepository walletRepository,
            CbdcLedgerEntryRepository ledgerEntryRepository,
            CbdcAuditDecisionRepository auditDecisionRepository,
            CbdcJisrCorridorGateway corridorGateway,
            CbdcJisrSanctionsPort sanctionsPort,
            CbdcOutboxRepository outboxRepository,
            ObjectMapper objectMapper,
            Clock clock,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.properties = properties;
        this.settlementRepository = settlementRepository;
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.auditDecisionRepository = auditDecisionRepository;
        this.corridorGateway = corridorGateway;
        this.sanctionsPort = sanctionsPort;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.meterRegistry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
    }

    public record SettleCommand(
            String idempotencyKey,
            String corridorId,
            String sourceWalletId,
            String counterpartyCbCode,
            String counterpartyWalletRef,
            BigInteger sourceAmountMinor,
            String sourceCurrency,
            String targetCurrency,
            String actorSubject,
            String traceparent
    ) {
    }

    public record ReviewCommand(
            String settlementId,
            String decision,
            String reason,
            String complianceOfficerSubject,
            String traceparent
    ) {
    }

    public record SettlementOutcome(CbdcJisrSettlement settlement, boolean idempotentReplay) {
    }

    @Transactional
    public SettlementOutcome settle(SettleCommand command) {
        Timer.Sample timerSample = Timer.start(meterRegistry);
        try {
            assertGlobalFeatureEnabled();
            assertRolloutSampled(command.idempotencyKey());
            validateSettleInput(command);

            CbdcJisrCorridor corridor = CbdcJisrCorridor.fromWireCode(command.corridorId());
            if (!corridor.sourceCurrency().equals(command.sourceCurrency())
                    || !corridor.targetCurrency().equals(command.targetCurrency())) {
                throw new CbdcJourneyDeniedException(422, "currency_mismatch",
                        "Corridor " + corridor.wireCode() + " requires "
                                + corridor.sourceCurrency() + "->" + corridor.targetCurrency());
            }

            String reqHash = requestHash(corridor, command);
            Optional<CbdcJisrSettlement> existing = settlementRepository
                    .findByCorridorAndIdempotencyKey(corridor.wireCode(), command.idempotencyKey().trim());
            meterRegistry.counter("cbdc.jisr.db.queries").increment();
            if (existing.isPresent()) {
                CbdcJisrSettlement prior = existing.get();
                if (!prior.reqHash().equals(reqHash)) {
                    throw new CbdcJourneyException(409, "idempotency_conflict",
                            "Idempotency-Key reused with different Jisr settlement parameters");
                }
                return new SettlementOutcome(prior, true);
            }

            String traceparent = CbdcTraceparentSupport.normalizeOrGenerate(command.traceparent());
            Instant now = clock.instant();
            String settlementId = "jisr-" + UUID.randomUUID();
            String executionId = "exec-jisr-" + UUID.randomUUID();
            String auditId = "aud-jisr-" + UUID.randomUUID();

            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(command.sourceWalletId())
                    .orElseThrow(() -> new CbdcJourneyException(404, "wallet_not_found",
                            "Source wallet not found: " + command.sourceWalletId()));
            meterRegistry.counter("cbdc.jisr.db.queries").increment();
            wallet.assertActive();
            if (!wallet.getCurrency().equals(corridor.sourceCurrency())) {
                throw new CbdcJourneyDeniedException(422, "currency_mismatch", "Source wallet currency mismatch");
            }
            if (wallet.getBalanceMinor().compareTo(command.sourceAmountMinor()) < 0) {
                throw new CbdcJourneyDeniedException(422, "insufficient_balance",
                        "Insufficient wallet balance for Jisr settlement");
            }

            boolean sanctioned = sanctionsPort.isSanctioned(
                    command.counterpartyCbCode(), command.counterpartyWalletRef());
            boolean aboveThreshold = command.sourceAmountMinor()
                    .compareTo(BigInteger.valueOf(properties.getHitlAmountThresholdMinor())) > 0;

            if (sanctioned || aboveThreshold) {
                String holdReason = sanctioned
                        ? "SANCTIONS_SCREEN_HIT"
                        : "AMOUNT_ABOVE_HITL_THRESHOLD";
                CbdcJisrSettlement held = createHeldSettlement(
                        settlementId, executionId, corridor, command, reqHash, auditId,
                        traceparent, now, holdReason);
                CbdcJisrSettlement saved = settlementRepository.saveNew(held);
                auditDecisionRepository.save(new CbdcAuditDecision(
                        auditId, CbdcJourneyCode.DD_17, "JISR_HELD", holdReason,
                        command.actorSubject(), settlementId, command.sourceWalletId(), traceparent, now));
                outboxRepository.save(buildHeldOutbox(saved));
                meterRegistry.counter("cbdc.jisr.db.queries").increment(3);
                return new SettlementOutcome(saved, false);
            }

            return executeAtomicSettlement(
                    settlementId, executionId, corridor, command, reqHash, auditId,
                    traceparent, now, wallet);
        } catch (RuntimeException ex) {
            meterRegistry.counter("cbdc.jisr.settlement.errors").increment();
            if (!(ex instanceof CbdcJourneyException)) {
                log.error("Unexpected failure settling Jisr corridor {} key={}",
                        command.corridorId(), command.idempotencyKey(), ex);
            }
            throw ex;
        } finally {
            timerSample.stop(meterRegistry.timer("cbdc.jisr.settlement.duration"));
        }
    }

    @Transactional
    public CbdcJisrSettlement review(ReviewCommand command) {
        Timer.Sample timerSample = Timer.start(meterRegistry);
        try {
            assertGlobalFeatureEnabled();
            if (command.decision() == null || (!"APPROVE".equals(command.decision()) && !"REJECT".equals(command.decision()))) {
                throw new CbdcJourneyException(400, "invalid_review_decision", "decision must be APPROVE or REJECT");
            }
            CbdcJisrSettlement settlement = settlementRepository.findByIdForUpdate(command.settlementId())
                    .orElseThrow(() -> new CbdcJourneyException(404, "jisr_settlement_not_found",
                            "Jisr settlement not found: " + command.settlementId()));
            if (settlement.status() != CbdcJisrSettlement.Status.PENDING_HITL) {
                throw new CbdcJourneyException(409, "jisr_review_conflict",
                        "Settlement is already finalized with status " + settlement.status());
            }
            if (settlement.initiatedBy() != null && settlement.initiatedBy().equals(command.complianceOfficerSubject())) {
                throw new CbdcJourneyDeniedException(403, "forbidden",
                        "Separation of duties forbids the initiator from reviewing their own Jisr settlement");
            }

            Instant now = clock.instant();
            String traceparent = CbdcTraceparentSupport.normalizeOrGenerate(command.traceparent());
            String reviewAuditId = "aud-jisr-rev-" + UUID.randomUUID();

            if ("REJECT".equals(command.decision())) {
                String rejectReason = command.reason() == null || command.reason().isBlank()
                        ? "COMPLIANCE_REJECTED"
                        : command.reason().trim();
                List<CbdcJisrSettlement.Leg> reversedLegs = settlement.legs().stream()
                        .map(leg -> new CbdcJisrSettlement.Leg(
                                leg.legId(), leg.settlementId(), leg.legSide(), leg.ledgerEntryId(),
                                leg.currency(), leg.amountMinor(), CbdcJisrSettlement.LegStatus.REVERSED, null))
                        .toList();
                CbdcJisrSettlement rejected = new CbdcJisrSettlement(
                        settlement.settlementId(), settlement.executionId(), settlement.corridorId(),
                        settlement.sourceWalletId(), settlement.counterpartyCbCode(), settlement.counterpartyWalletRef(),
                        settlement.sourceCurrency(), settlement.targetCurrency(), settlement.sourceAmountMinor(),
                        settlement.fxRateBps(), settlement.targetAmountMinor(), null, settlement.dryRun(),
                        CbdcJisrSettlement.Status.REJECTED, settlement.initiatedBy(), settlement.hitlChallengeId(),
                        rejectReason, command.complianceOfficerSubject(), now,
                        settlement.idempotencyKey(), settlement.reqHash(), reviewAuditId,
                        settlement.eventId(), traceparent, settlement.createdAt(), null, reversedLegs
                );
                CbdcJisrSettlement saved = settlementRepository.saveUpdated(rejected);
                auditDecisionRepository.save(new CbdcAuditDecision(
                        reviewAuditId, CbdcJourneyCode.DD_17, "JISR_REJECTED", rejectReason,
                        command.complianceOfficerSubject(), settlement.settlementId(), settlement.sourceWalletId(),
                        traceparent, now));
                return saved;
            }

            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(settlement.sourceWalletId())
                    .orElseThrow(() -> new CbdcJourneyException(404, "wallet_not_found",
                            "Source wallet not found: " + settlement.sourceWalletId()));
            wallet.assertActive();
            if (wallet.getBalanceMinor().compareTo(settlement.sourceAmountMinor()) < 0) {
                throw new CbdcJourneyDeniedException(422, "insufficient_balance",
                        "Insufficient wallet balance for Jisr HITL approval");
            }
            wallet.debitForTransfer(settlement.sourceAmountMinor(), false);
            walletRepository.save(wallet);

            CbdcJisrCorridor corridor = CbdcJisrCorridor.fromWireCode(settlement.corridorId());
            meterRegistry.counter("cbdc.jisr.corridor.io.calls").increment();
            CbdcJisrCorridorGateway.BilateralSettlementReceipt receipt = corridorGateway.settleBilateral(
                    new CbdcJisrCorridorGateway.BilateralSettlementCommand(
                            settlement.settlementId(), corridor, settlement.sourceWalletId(),
                            settlement.counterpartyCbCode(), settlement.counterpartyWalletRef(),
                            settlement.sourceAmountMinor(), traceparent));

            String eventId = UUID.randomUUID().toString();
            List<CbdcJisrSettlement.Leg> postedLegs = buildPostedLegs(
                    settlement.settlementId(), corridor, settlement.sourceAmountMinor(),
                    receipt.targetAmountMinor(), receipt.settledAt());
            String sourceLedgerEntryId = postedLegs.getFirst().ledgerEntryId();
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    sourceLedgerEntryId, settlement.executionId(), CbdcLedgerEntry.EntryType.JISR_BILATERAL_DEBIT,
                    wallet.getWalletId(), wallet.getLinkedDepositAccountId(), settlement.sourceAmountMinor(),
                    corridor.sourceCurrency(), wallet.getBalanceMinor(), traceparent, receipt.settledAt(),
                    settlement.settlementId()));
            String approveReason = command.reason() == null || command.reason().isBlank()
                    ? "COMPLIANCE_APPROVED"
                    : command.reason().trim();
            CbdcJisrSettlement settled = new CbdcJisrSettlement(
                    settlement.settlementId(), settlement.executionId(), settlement.corridorId(),
                    settlement.sourceWalletId(), settlement.counterpartyCbCode(), settlement.counterpartyWalletRef(),
                    settlement.sourceCurrency(), settlement.targetCurrency(), settlement.sourceAmountMinor(),
                    receipt.fxRateBps(), receipt.targetAmountMinor(), receipt.jisrTxRef(), receipt.dryRun(),
                    CbdcJisrSettlement.Status.SETTLED, settlement.initiatedBy(), settlement.hitlChallengeId(),
                    settlement.complianceHoldReason(), command.complianceOfficerSubject(), now,
                    settlement.idempotencyKey(), settlement.reqHash(), reviewAuditId,
                    eventId, traceparent, settlement.createdAt(), receipt.settledAt(), postedLegs
            );
            CbdcJisrSettlement saved = settlementRepository.saveUpdated(settled);
            auditDecisionRepository.save(new CbdcAuditDecision(
                    reviewAuditId, CbdcJourneyCode.DD_17, "JISR_SETTLED", approveReason,
                    command.complianceOfficerSubject(), settlement.settlementId(), wallet.getWalletId(),
                    traceparent, now));
            outboxRepository.save(buildSettledOutbox(saved));
            return saved;
        } catch (RuntimeException ex) {
            meterRegistry.counter("cbdc.jisr.settlement.errors").increment();
            if (!(ex instanceof CbdcJourneyException)) {
                log.error("Unexpected failure reviewing Jisr settlement {}", command.settlementId(), ex);
            }
            throw ex;
        } finally {
            timerSample.stop(meterRegistry.timer("cbdc.jisr.settlement.duration"));
        }
    }

    @Transactional(readOnly = true)
    public List<CbdcJisrSettlement> listByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) {
        assertGlobalFeatureEnabled();
        CbdcJisrCorridor corridor = CbdcJisrCorridor.fromWireCode(corridorId);
        meterRegistry.counter("cbdc.jisr.db.queries").increment();
        return settlementRepository.findByCorridorKeyset(
                corridor.wireCode(), cursorCreatedAt, cursorSettlementId, limit);
    }

    private SettlementOutcome executeAtomicSettlement(
            String settlementId,
            String executionId,
            CbdcJisrCorridor corridor,
            SettleCommand command,
            String reqHash,
            String auditId,
            String traceparent,
            Instant now,
            CbdcLedgerWallet wallet
    ) {
        wallet.debitForTransfer(command.sourceAmountMinor(), false);
        walletRepository.save(wallet);

        meterRegistry.counter("cbdc.jisr.corridor.io.calls").increment();
        CbdcJisrCorridorGateway.BilateralSettlementReceipt receipt = corridorGateway.settleBilateral(
                new CbdcJisrCorridorGateway.BilateralSettlementCommand(
                        settlementId, corridor, command.sourceWalletId(),
                        command.counterpartyCbCode(), command.counterpartyWalletRef(),
                        command.sourceAmountMinor(), traceparent));

        String eventId = UUID.randomUUID().toString();
        List<CbdcJisrSettlement.Leg> postedLegs = buildPostedLegs(
                settlementId, corridor, command.sourceAmountMinor(),
                receipt.targetAmountMinor(), receipt.settledAt());
        String sourceLedgerEntryId = postedLegs.getFirst().ledgerEntryId();
        ledgerEntryRepository.save(new CbdcLedgerEntry(
                sourceLedgerEntryId, executionId, CbdcLedgerEntry.EntryType.JISR_BILATERAL_DEBIT,
                wallet.getWalletId(), wallet.getLinkedDepositAccountId(), command.sourceAmountMinor(),
                corridor.sourceCurrency(), wallet.getBalanceMinor(), traceparent, receipt.settledAt(),
                settlementId));
        CbdcJisrSettlement settled = new CbdcJisrSettlement(
                settlementId, executionId, corridor.wireCode(), command.sourceWalletId(),
                command.counterpartyCbCode(), command.counterpartyWalletRef(),
                corridor.sourceCurrency(), corridor.targetCurrency(), command.sourceAmountMinor(),
                receipt.fxRateBps(), receipt.targetAmountMinor(), receipt.jisrTxRef(), receipt.dryRun(),
                CbdcJisrSettlement.Status.SETTLED, command.actorSubject(), null, null, null, null,
                command.idempotencyKey().trim(), reqHash, auditId, eventId, traceparent,
                now, receipt.settledAt(), postedLegs
        );
        CbdcJisrSettlement saved = settlementRepository.saveNew(settled);
        auditDecisionRepository.save(new CbdcAuditDecision(
                auditId, CbdcJourneyCode.DD_17, "JISR_SETTLED", "ATOMIC_BILATERAL_SETTLEMENT",
                command.actorSubject(), settlementId, wallet.getWalletId(), traceparent, now));
        outboxRepository.save(buildSettledOutbox(saved));
        meterRegistry.counter("cbdc.jisr.db.queries").increment(5);
        return new SettlementOutcome(saved, false);
    }

    private CbdcJisrSettlement createHeldSettlement(
            String settlementId,
            String executionId,
            CbdcJisrCorridor corridor,
            SettleCommand command,
            String reqHash,
            String auditId,
            String traceparent,
            Instant now,
            String holdReason
    ) {
        BigInteger quotedTarget = corridor.convertToTargetMinor(command.sourceAmountMinor());
        String eventId = UUID.randomUUID().toString();
        String challengeId = "hitl-jisr-" + UUID.randomUUID();
        List<CbdcJisrSettlement.Leg> pendingLegs = List.of(
                new CbdcJisrSettlement.Leg(
                        "leg-src-" + UUID.randomUUID(), settlementId,
                        CbdcJisrSettlement.LegSide.SOURCE_DEBIT, null,
                        corridor.sourceCurrency(), command.sourceAmountMinor(),
                        CbdcJisrSettlement.LegStatus.PENDING_HITL, null),
                new CbdcJisrSettlement.Leg(
                        "leg-tgt-" + UUID.randomUUID(), settlementId,
                        CbdcJisrSettlement.LegSide.TARGET_CREDIT, null,
                        corridor.targetCurrency(), quotedTarget,
                        CbdcJisrSettlement.LegStatus.PENDING_HITL, null)
        );
        return new CbdcJisrSettlement(
                settlementId, executionId, corridor.wireCode(), command.sourceWalletId(),
                command.counterpartyCbCode(), command.counterpartyWalletRef(),
                corridor.sourceCurrency(), corridor.targetCurrency(), command.sourceAmountMinor(),
                corridor.fxRateBps(), quotedTarget, null, properties.isDryRun(),
                CbdcJisrSettlement.Status.PENDING_HITL, command.actorSubject(), challengeId, holdReason, null, null,
                command.idempotencyKey().trim(), reqHash, auditId, eventId, traceparent,
                now, null, pendingLegs
        );
    }

    private static List<CbdcJisrSettlement.Leg> buildPostedLegs(
            String settlementId,
            CbdcJisrCorridor corridor,
            BigInteger sourceAmountMinor,
            BigInteger targetAmountMinor,
            Instant settledAt
    ) {
        return List.of(
                new CbdcJisrSettlement.Leg(
                        "leg-src-" + UUID.randomUUID(), settlementId,
                        CbdcJisrSettlement.LegSide.SOURCE_DEBIT,
                        "le-jisr-src-" + UUID.randomUUID(),
                        corridor.sourceCurrency(), sourceAmountMinor,
                        CbdcJisrSettlement.LegStatus.POSTED, settledAt),
                new CbdcJisrSettlement.Leg(
                        "leg-tgt-" + UUID.randomUUID(), settlementId,
                        CbdcJisrSettlement.LegSide.TARGET_CREDIT,
                        "ext-jisr-tgt-" + UUID.randomUUID(),
                        corridor.targetCurrency(), targetAmountMinor,
                        CbdcJisrSettlement.LegStatus.POSTED, settledAt)
        );
    }

    private CbdcOutboxEvent buildSettledOutbox(CbdcJisrSettlement s) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("journeyCode", CbdcJourneyCode.DD_17.wireCode());
        payload.put("settlementId", s.settlementId());
        payload.put("corridorId", s.corridorId());
        payload.put("sourceWalletId", s.sourceWalletId());
        payload.put("counterpartyCbCode", s.counterpartyCbCode());
        payload.put("sourceAmountMinor", s.sourceAmountMinor().toString());
        payload.put("targetAmountMinor", s.targetAmountMinor().toString());
        payload.put("fxRateBps", s.fxRateBps());
        payload.put("jisrTxRef", s.jisrTxRef());
        payload.put("dryRun", s.dryRun());
        payload.put("settledAt", s.settledAt().toString());
        return new CbdcOutboxEvent(
                s.eventId(),
                TOPIC_JISR_SETTLED,
                "CbdcJisrSettlementSettledEvent",
                CE_SPECVERSION,
                CE_SOURCE,
                s.settledAt(),
                s.traceparent(),
                "DD-17",
                toJson(payload),
                CbdcOutboxEvent.DeliveryStatus.PENDING
        );
    }

    private CbdcOutboxEvent buildHeldOutbox(CbdcJisrSettlement s) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("journeyCode", CbdcJourneyCode.DD_17.wireCode());
        payload.put("settlementId", s.settlementId());
        payload.put("corridorId", s.corridorId());
        payload.put("sourceWalletId", s.sourceWalletId());
        payload.put("hitlChallengeId", s.hitlChallengeId());
        payload.put("holdReason", s.complianceHoldReason());
        payload.put("heldAt", s.createdAt().toString());
        return new CbdcOutboxEvent(
                s.eventId(),
                TOPIC_JISR_HELD,
                "CbdcJisrSettlementHeldEvent",
                CE_SPECVERSION,
                CE_SOURCE,
                s.createdAt(),
                s.traceparent(),
                "DD-17",
                toJson(payload),
                CbdcOutboxEvent.DeliveryStatus.PENDING
        );
    }

    private void assertGlobalFeatureEnabled() {
        if (!properties.isEnabled() || properties.getRolloutPercent() <= 0) {
            throw new CbdcJourneyException(503, "jisr_feature_disabled",
                    "Jisr bilateral settlement feature is currently disabled");
        }
    }

    private void assertRolloutSampled(String routingKey) {
        int pct = properties.getRolloutPercent();
        if (pct < 100 && routingKey != null) {
            int bucket = Math.floorMod(routingKey.hashCode(), 100);
            if (bucket >= pct) {
                throw new CbdcJourneyException(503, "jisr_feature_disabled",
                        "Jisr bilateral settlement rollout gate excluded this request");
            }
        }
    }

    private static void validateSettleInput(SettleCommand command) {
        if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
            throw new CbdcJourneyException(400, "missing_idempotency_key", "Idempotency-Key header is required");
        }
        if (command.sourceAmountMinor() == null || command.sourceAmountMinor().compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "sourceAmountMinor must be positive");
        }
    }

    private static String requestHash(CbdcJisrCorridor corridor, SettleCommand command) {
        String canonical = String.join("|",
                corridor.wireCode(),
                command.sourceWalletId().trim(),
                command.counterpartyCbCode().trim().toUpperCase(Locale.ROOT),
                command.counterpartyWalletRef().trim(),
                command.sourceAmountMinor().toString(),
                corridor.sourceCurrency(),
                corridor.targetCurrency());
        return CbdcTraceparentSupport.sha256Hex(canonical);
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize Jisr outbox payload", e);
        }
    }
}
