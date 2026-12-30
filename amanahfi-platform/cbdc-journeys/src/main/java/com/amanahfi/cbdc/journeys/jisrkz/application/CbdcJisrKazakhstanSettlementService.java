package com.amanahfi.cbdc.journeys.jisrkz.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanControlState;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanCorridor;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanSettlement;
import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanGatewayPort;
import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanSanctionsPort;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config.CbdcJisrKazakhstanProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Application orchestrator for ELMS-101:
 * [DDH] Jisr Kazakhstan corridor (NBK lead participant): multi-CBDC cross-border settlement & governance.
 * Coordinates distinct local transactions via {@link CbdcJisrKazakhstanTransactionalSteps} so remote corridor
 * dispatch never runs inside an open database transaction, and triggers automatic reversal compensation on gateway failure.
 */
@Service
public class CbdcJisrKazakhstanSettlementService {

    private final CbdcJisrKazakhstanProperties properties;
    private final CbdcJisrKazakhstanTransactionalSteps txSteps;
    private final CbdcJisrKazakhstanAuditWriter auditWriter;
    private final CbdcJisrKazakhstanGatewayPort gatewayPort;
    private final CbdcJisrKazakhstanSanctionsPort sanctionsPort;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CbdcJisrKazakhstanSettlementService(
            CbdcJisrKazakhstanProperties properties,
            CbdcJisrKazakhstanTransactionalSteps txSteps,
            CbdcJisrKazakhstanAuditWriter auditWriter,
            CbdcJisrKazakhstanGatewayPort gatewayPort,
            CbdcJisrKazakhstanSanctionsPort sanctionsPort,
            Clock clock,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.properties = properties;
        this.txSteps = txSteps;
        this.auditWriter = auditWriter;
        this.gatewayPort = gatewayPort;
        this.sanctionsPort = sanctionsPort;
        this.clock = clock;
        this.meterRegistry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
    }

    public record InitiateSettlementCommand(
            String idempotencyKey,
            String corridorId,
            String leadParticipantCbCode,
            String participantBankCode,
            String sourceWalletId,
            String counterpartyWalletRef,
            BigInteger sourceAmountMinor,
            String sourceCurrency,
            String targetCurrency,
            String actorSubject,
            String traceparent
    ) {
    }

    public record ReviewSettlementCommand(
            String settlementId,
            String decision,
            String reason,
            String complianceOfficerSubject,
            String traceparent
    ) {
    }

    public record SettlementOutcome(
            CbdcJisrKazakhstanSettlement settlement,
            boolean idempotentReplay
    ) {
    }

    public record CorridorGovernanceView(
            String corridorId,
            String homeCentralBankCode,
            String leadParticipantCbCode,
            String sourceCurrency,
            String targetCurrency,
            long fxRateBps,
            boolean enabled,
            boolean dryRun,
            String governanceStatus,
            boolean settlementPermitted,
            List<String> onboardedKazakhstanBanks
    ) {
    }

    public CorridorGovernanceView getCorridorGovernance() {
        return new CorridorGovernanceView(
                CbdcJisrKazakhstanCorridor.CORRIDOR_UAE_KZ,
                CbdcJisrKazakhstanCorridor.HOME_CB_CBUAE,
                CbdcJisrKazakhstanCorridor.LEAD_CB_NBK,
                CbdcJisrKazakhstanCorridor.CURRENCY_AED,
                CbdcJisrKazakhstanCorridor.CURRENCY_KZT,
                properties.getFxRateBps(),
                properties.isEnabled(),
                properties.isDryRun(),
                properties.getGovernanceStatus().name(),
                properties.isEnabled() && properties.getGovernanceStatus().isSettlementPermitted(),
                properties.normalizedOnboardedBanks().stream().sorted().toList()
        );
    }

    public SettlementOutcome initiateAndSettle(InitiateSettlementCommand cmd)
            throws CbdcJisrKazakhstanBusinessException {
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcomeTag = "error";
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        try {
            String normalizedIdemKey = normalizeRequiredIdempotencyKey(cmd.idempotencyKey());
            String canonicalHash = computeRequestHash(cmd);

            // 1. Idempotency replay check before feature/rollout gates so settled/held replays stay deterministic
            Optional<CbdcJisrKazakhstanSettlement> existing = txSteps.findExistingByIdempotencyKey(
                    CbdcJisrKazakhstanCorridor.CORRIDOR_UAE_KZ,
                    normalizedIdemKey
            );
            if (existing.isPresent()) {
                CbdcJisrKazakhstanSettlement found = existing.get();
                if (!found.reqHash().equals(canonicalHash)) {
                    auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                            "IDEMPOTENCY_PAYLOAD_MISMATCH", resolvedTrace);
                    throw new CbdcJisrKazakhstanBusinessException(
                            409,
                            "idempotency_conflict",
                            "Idempotency-Key already used with a different Jisr Kazakhstan settlement payload"
                    );
                }
                outcomeTag = "replay";
                meterRegistry.counter("cbdc.jisr.kz.settlements", "outcome", "replay").increment();
                return new SettlementOutcome(found, true);
            }

            // 2. Kill switch, rollout percentage, and NBK multi-lead governance readiness checks
            assertFeatureAndGovernanceReady(normalizedIdemKey, cmd.actorSubject(), cmd.sourceWalletId(), resolvedTrace);

            CbdcJisrKazakhstanCorridor corridor = CbdcJisrKazakhstanCorridor.uaeToKazakhstanNbk(
                    properties.getFxRateBps(),
                    properties.normalizedOnboardedBanks()
            );
            try {
                corridor.validateCorridorAndCurrencies(
                        cmd.corridorId(),
                        cmd.leadParticipantCbCode(),
                        cmd.sourceCurrency(),
                        cmd.targetCurrency()
                );
                corridor.assertCommercialBankOnboarded(cmd.participantBankCode());
            } catch (CbdcJisrKazakhstanBusinessException validationEx) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                        validationEx.code() + ": " + validationEx.getMessage(), resolvedTrace);
                throw validationEx;
            }

            if (cmd.counterpartyWalletRef() == null || cmd.counterpartyWalletRef().isBlank()) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                        "MISSING_COUNTERPARTY_WALLET", resolvedTrace);
                throw new CbdcJisrKazakhstanBusinessException(
                        400,
                        "invalid_counterparty_wallet",
                        "counterpartyWalletRef is required"
                );
            }

            BigInteger targetKztMinor;
            try {
                targetKztMinor = corridor.convertAedToKztMinor(cmd.sourceAmountMinor());
            } catch (CbdcJisrKazakhstanBusinessException amountEx) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                        amountEx.code(), resolvedTrace);
                throw amountEx;
            }

            // 3. Off-bridge sanctions screening & HITL threshold check
            String normalizedBank = cmd.participantBankCode().trim().toUpperCase(Locale.ROOT);
            String normalizedCounterpartyRef = cmd.counterpartyWalletRef().trim();
            CbdcJisrKazakhstanSanctionsPort.ScreeningOutcome screening =
                    sanctionsPort.screen(normalizedBank, normalizedCounterpartyRef);
            boolean aboveThreshold = cmd.sourceAmountMinor()
                    .compareTo(BigInteger.valueOf(properties.getHitlAmountThresholdMinor())) > 0;
            boolean holdForReview = screening.hit() || aboveThreshold;
            String holdReason = screening.hit()
                    ? "SANCTIONS_HIT:" + screening.reason()
                    : (aboveThreshold ? "AMOUNT_EXCEEDS_HITL_THRESHOLD" : null);

            String settlementId = normalizedIdemKey;
            String executionId = "exec-jisrkz-" + UUID.randomUUID();
            Instant now = Instant.now(clock);
            CbdcAuditDecision initAudit = auditWriter.recordIndependentAudit(
                    holdForReview ? "HELD_PENDING_REVIEW" : "INITIATED",
                    holdForReview ? holdReason : "JISR_KZ_INITIATED",
                    cmd.actorSubject(),
                    settlementId,
                    cmd.sourceWalletId(),
                    resolvedTrace
            );

            CbdcJisrKazakhstanSettlement initial = new CbdcJisrKazakhstanSettlement(
                    settlementId,
                    executionId,
                    corridor.corridorId(),
                    corridor.leadParticipantCbCode(),
                    normalizedBank,
                    cmd.sourceWalletId().trim(),
                    normalizedCounterpartyRef,
                    corridor.sourceCurrency(),
                    corridor.targetCurrency(),
                    cmd.sourceAmountMinor(),
                    corridor.fxRateBps(),
                    targetKztMinor,
                    properties.getGovernanceStatus().name(),
                    CbdcJisrKazakhstanControlState.INITIATED,
                    properties.isDryRun(),
                    null,
                    cmd.actorSubject(),
                    holdReason,
                    null,
                    null,
                    normalizedIdemKey,
                    canonicalHash,
                    initAudit.auditId(),
                    UUID.randomUUID().toString(),
                    resolvedTrace,
                    now,
                    null,
                    null,
                    null,
                    null
            );

            // Transaction 1: Commit INITIATED Control Record
            CbdcJisrKazakhstanSettlement initiated;
            try {
                initiated = txSteps.createInitiatedControlRecord(initial, holdForReview);
            } catch (CbdcJisrKazakhstanBusinessException txEx) {
                auditDenied(cmd.actorSubject(), settlementId, cmd.sourceWalletId(), txEx.code(), resolvedTrace);
                throw txEx;
            }

            if (holdForReview) {
                outcomeTag = "held_hitl";
                meterRegistry.counter("cbdc.jisr.kz.settlements", "outcome", "held_hitl").increment();
                return new SettlementOutcome(initiated, false);
            }

            // Execute booking -> off-tx gateway dispatch -> settlement (or automatic compensation)
            CbdcJisrKazakhstanSettlement completed = executeBookDispatchAndSettle(
                    initiated.settlementId(),
                    null,
                    cmd.actorSubject(),
                    resolvedTrace
            );
            outcomeTag = "settled";
            meterRegistry.counter("cbdc.jisr.kz.settlements", "outcome", "settled").increment();
            return new SettlementOutcome(completed, false);
        } finally {
            sample.stop(meterRegistry.timer("cbdc.jisr.kz.latency", "outcome", outcomeTag));
        }
    }

    public CbdcJisrKazakhstanSettlement reviewHeldSettlement(ReviewSettlementCommand cmd)
            throws CbdcJisrKazakhstanBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        CbdcJisrKazakhstanSettlement current = txSteps.getRequiredById(cmd.settlementId());

        if (current.initiatedBy().equals(cmd.complianceOfficerSubject())) {
            auditDenied(cmd.complianceOfficerSubject(), current.settlementId(), current.sourceWalletId(),
                    "MAKER_CHECKER_SOD_VIOLATION", resolvedTrace);
            throw new CbdcJisrKazakhstanBusinessException(
                    403,
                    "forbidden",
                    "Maker-checker Separation of Duties violation: initiating operator cannot review own Jisr Kazakhstan settlement"
            );
        }

        if (current.controlState() != CbdcJisrKazakhstanControlState.INITIATED) {
            throw new CbdcJisrKazakhstanBusinessException(
                    409,
                    "jisr_kz_illegal_state_transition",
                    "Only INITIATED held settlements can be reviewed; current state: " + current.controlState()
            );
        }

        String normalizedDecision = cmd.decision() == null ? "" : cmd.decision().trim().toUpperCase(Locale.ROOT);
        if ("REJECT".equals(normalizedDecision) || "REJECTED".equals(normalizedDecision)) {
            String reason = (cmd.reason() == null || cmd.reason().isBlank())
                    ? "COMPLIANCE_REJECTED"
                    : cmd.reason().trim();
            CbdcAuditDecision rejectAudit = auditWriter.recordIndependentAudit(
                    "REVERSED",
                    reason,
                    cmd.complianceOfficerSubject(),
                    current.settlementId(),
                    current.sourceWalletId(),
                    resolvedTrace
            );
            meterRegistry.counter("cbdc.jisr.kz.settlements", "outcome", "rejected").increment();
            return txSteps.compensateOrRejectToReversed(
                    current.settlementId(),
                    cmd.complianceOfficerSubject(),
                    reason,
                    rejectAudit.auditId()
            );
        }

        if (!"APPROVE".equals(normalizedDecision) && !"APPROVED".equals(normalizedDecision)) {
            throw new CbdcJisrKazakhstanBusinessException(
                    400,
                    "invalid_review_decision",
                    "Review decision must be APPROVE or REJECT"
            );
        }

        return executeBookDispatchAndSettle(
                current.settlementId(),
                cmd.complianceOfficerSubject(),
                cmd.complianceOfficerSubject(),
                resolvedTrace
        );
    }

    public CbdcJisrKazakhstanSettlement getSettlement(String settlementId)
            throws CbdcJisrKazakhstanBusinessException {
        return txSteps.getRequiredById(settlementId);
    }

    public List<CbdcJisrKazakhstanSettlement> listByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) throws CbdcJisrKazakhstanBusinessException {
        if (corridorId == null
                || !CbdcJisrKazakhstanCorridor.CORRIDOR_UAE_KZ.equals(
                corridorId.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "jisr_kz_corridor_unsupported",
                    "Unsupported Jisr Kazakhstan corridor: " + corridorId
            );
        }
        int boundedLimit = Math.min(Math.max(limit, 1), 100);
        return txSteps.listPageByCorridor(
                CbdcJisrKazakhstanCorridor.CORRIDOR_UAE_KZ,
                cursorCreatedAt,
                cursorSettlementId,
                boundedLimit
        );
    }

    private CbdcJisrKazakhstanSettlement executeBookDispatchAndSettle(
            String settlementId,
            String reviewerSubject,
            String actorSubject,
            String traceparent
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcAuditDecision bookAudit = auditWriter.recordIndependentAudit(
                "BOOKED",
                "JISR_KZ_SOURCE_DEBIT_BOOKED",
                actorSubject,
                settlementId,
                settlementId,
                traceparent
        );
        // Transaction 2: INITIATED -> BOOKED (debits AED wallet under PESSIMISTIC_WRITE & commits)
        CbdcJisrKazakhstanSettlement booked = txSteps.bookSettlement(
                settlementId,
                reviewerSubject,
                bookAudit.auditId()
        );

        // Outside any DB transaction: call Jisr NBK corridor gateway
        CbdcJisrKazakhstanGatewayPort.GatewayDispatchReceipt receipt;
        try {
            receipt = gatewayPort.dispatchSettlement(
                    new CbdcJisrKazakhstanGatewayPort.GatewayDispatchRequest(
                            booked.settlementId(),
                            booked.corridorId(),
                            booked.leadParticipantCbCode(),
                            booked.participantBankCode(),
                            booked.sourceWalletId(),
                            booked.counterpartyWalletRef(),
                            booked.sourceAmountMinor(),
                            booked.sourceCurrency(),
                            booked.targetAmountMinor(),
                            booked.targetCurrency(),
                            booked.fxRateBps(),
                            traceparent
                    )
            );
        } catch (CbdcJisrKazakhstanBusinessException gatewayEx) {
            // Saga compensation Transaction 3b: BOOKED -> REVERSED (refunds AED wallet atomically)
            CbdcAuditDecision revAudit = auditWriter.recordIndependentAudit(
                    "REVERSED",
                    "GATEWAY_COMPENSATION:" + gatewayEx.code(),
                    actorSubject,
                    booked.settlementId(),
                    booked.sourceWalletId(),
                    traceparent
            );
            txSteps.compensateOrRejectToReversed(
                    booked.settlementId(),
                    actorSubject,
                    "GATEWAY_DISPATCH_FAILED:" + gatewayEx.code(),
                    revAudit.auditId()
            );
            meterRegistry.counter("cbdc.jisr.kz.settlements", "outcome", "compensated").increment();
            throw gatewayEx;
        }

        // Transaction 3a: BOOKED -> SETTLED + Transactional Outbox CloudEvent
        CbdcAuditDecision settleAudit = auditWriter.recordIndependentAudit(
                "SETTLED",
                "JISR_KZ_NBK_SETTLED:" + receipt.jisrGatewayRef(),
                actorSubject,
                booked.settlementId(),
                booked.sourceWalletId(),
                traceparent
        );
        return txSteps.markSettled(booked.settlementId(), receipt.jisrGatewayRef(), settleAudit.auditId());
    }

    private void assertFeatureAndGovernanceReady(
            String idempotencyKey,
            String actorSubject,
            String walletId,
            String traceparent
    ) throws CbdcJisrKazakhstanBusinessException {
        if (!properties.isEnabled()) {
            auditDenied(actorSubject, idempotencyKey, walletId, "FEATURE_DISABLED", traceparent);
            throw new CbdcJisrKazakhstanBusinessException(
                    503,
                    "jisr_kz_feature_disabled",
                    "Jisr Kazakhstan (NBK lead participant) corridor feature flag is disabled"
            );
        }
        try {
            properties.getGovernanceStatus().assertSettlementPermitted();
        } catch (CbdcJisrKazakhstanBusinessException govEx) {
            auditDenied(actorSubject, idempotencyKey, walletId, govEx.code(), traceparent);
            throw govEx;
        }
        int pct = properties.getRolloutPercent();
        if (pct <= 0 || (pct < 100 && Math.floorMod(idempotencyKey.hashCode(), 100) >= pct)) {
            auditDenied(actorSubject, idempotencyKey, walletId, "ROLLOUT_GATED", traceparent);
            throw new CbdcJisrKazakhstanBusinessException(
                    503,
                    "jisr_kz_rollout_gated",
                    "Jisr Kazakhstan corridor settlement is outside active staged rollout percentage"
            );
        }
    }

    private void auditDenied(
            String actorSubject,
            String settlementRef,
            String walletId,
            String reason,
            String traceparent
    ) {
        meterRegistry.counter("cbdc.jisr.kz.settlements", "outcome", "denied").increment();
        auditWriter.recordIndependentAudit("DENIED", reason, actorSubject, settlementRef, walletId, traceparent);
    }

    private static String normalizeRequiredIdempotencyKey(String rawKey)
            throws CbdcJisrKazakhstanBusinessException {
        try {
            return CbdcTransferIdPolicy.normalize(rawKey);
        } catch (Exception ex) {
            throw new CbdcJisrKazakhstanBusinessException(
                    400,
                    "invalid_idempotency_key",
                    ex.getMessage()
            );
        }
    }

    private static String computeRequestHash(InitiateSettlementCommand cmd) {
        String canonical = String.join("|",
                safeUpper(cmd.corridorId()),
                safeUpper(cmd.leadParticipantCbCode()),
                safeUpper(cmd.participantBankCode()),
                safeTrim(cmd.sourceWalletId()),
                safeTrim(cmd.counterpartyWalletRef()),
                cmd.sourceAmountMinor() == null ? "null" : cmd.sourceAmountMinor().toString(),
                safeUpper(cmd.sourceCurrency()),
                safeUpper(cmd.targetCurrency())
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String safeUpper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
