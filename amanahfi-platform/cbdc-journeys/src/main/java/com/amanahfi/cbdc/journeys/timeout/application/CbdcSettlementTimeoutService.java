package com.amanahfi.cbdc.journeys.timeout.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowReconciliationReport;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlement;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlementState;
import com.amanahfi.cbdc.journeys.timeout.infrastructure.config.CbdcTimeoutSweepProperties;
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
 * Application orchestrator for ELMS-143:
 * CBDC settlement timeout sweep-back and reconciliation (UC-CB-03 / ELMS-FS-23 / ELMS-F23).
 */
@Service
public class CbdcSettlementTimeoutService {

    private final CbdcTimeoutSweepProperties properties;
    private final CbdcSettlementTimeoutTransactionalSteps txSteps;
    private final CbdcSettlementTimeoutAuditWriter auditWriter;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CbdcSettlementTimeoutService(
            CbdcTimeoutSweepProperties properties,
            CbdcSettlementTimeoutTransactionalSteps txSteps,
            CbdcSettlementTimeoutAuditWriter auditWriter,
            Clock clock,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.properties = properties;
        this.txSteps = txSteps;
        this.auditWriter = auditWriter;
        this.clock = clock;
        this.meterRegistry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
    }

    public record BookEscrowCommand(
            String idempotencyKey,
            String sourceWalletId,
            String counterpartyRef,
            BigInteger amountMinor,
            String currency,
            Long timeoutSeconds,
            Instant explicitTimeoutAt,
            String actorSubject,
            String traceparent
    ) {
    }

    public record EscrowOutcome(CbdcEscrowSettlement settlement, boolean idempotentReplay) {
    }

    public EscrowOutcome initiateAndBookEscrow(BookEscrowCommand cmd)
            throws CbdcTimeoutSweepBusinessException {
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcomeTag = "error";
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        try {
            String normalizedKey = normalizeIdempotencyKey(cmd.idempotencyKey());
            String normalizedWallet = requireText(cmd.sourceWalletId(), "sourceWalletId");
            String normalizedCounterparty = requireText(cmd.counterpartyRef(), "counterpartyRef");
            String normalizedCurrency = requireText(cmd.currency(), "currency").toUpperCase(Locale.ROOT);
            if (!"AED".equals(normalizedCurrency)) {
                auditDenied(cmd.actorSubject(), normalizedKey, normalizedWallet, "CURRENCY_MISMATCH", resolvedTrace);
                throw new CbdcTimeoutSweepBusinessException(
                        422,
                        "currency_mismatch",
                        "CBDC escrow settlement supports AED only; received: " + normalizedCurrency
                );
            }
            if (cmd.amountMinor() == null || cmd.amountMinor().compareTo(BigInteger.ZERO) <= 0) {
                auditDenied(cmd.actorSubject(), normalizedKey, normalizedWallet, "INVALID_AMOUNT", resolvedTrace);
                throw new CbdcTimeoutSweepBusinessException(
                        400,
                        "invalid_amount",
                        "amountMinor must be strictly positive"
                );
            }

            String reqHash = computeHash(normalizedWallet, normalizedCounterparty, cmd.amountMinor(), normalizedCurrency);
            Optional<CbdcEscrowSettlement> existing = txSteps.findByWalletAndIdempotencyKey(normalizedWallet, normalizedKey);
            if (existing.isPresent()) {
                CbdcEscrowSettlement found = existing.get();
                if (!found.reqHash().equals(reqHash)) {
                    auditDenied(cmd.actorSubject(), normalizedKey, normalizedWallet, "IDEMPOTENCY_CONFLICT", resolvedTrace);
                    throw new CbdcTimeoutSweepBusinessException(
                            409,
                            "idempotency_conflict",
                            "Idempotency-Key already used with a different escrow settlement payload"
                    );
                }
                outcomeTag = "replay";
                meterRegistry.counter("cbdc.timeout.sweep.escrows", "outcome", "replay").increment();
                return new EscrowOutcome(found, true);
            }

            assertFeatureEnabledAndInRollout(normalizedKey, cmd.actorSubject(), normalizedWallet, resolvedTrace);

            Instant now = Instant.now(clock);
            Instant timeoutAt = resolveTimeoutAt(now, cmd.timeoutSeconds(), cmd.explicitTimeoutAt(),
                    cmd.actorSubject(), normalizedKey, normalizedWallet, resolvedTrace);

            CbdcAuditDecision initAudit = auditWriter.recordIndependentAudit(
                    "INITIATED",
                    "ESCROW_SETTLEMENT_INITIATED",
                    cmd.actorSubject(),
                    normalizedKey,
                    normalizedWallet,
                    resolvedTrace
            );

            CbdcEscrowSettlement initial = new CbdcEscrowSettlement(
                    normalizedKey,
                    "exec-escrow-" + UUID.randomUUID(),
                    normalizedWallet,
                    normalizedCounterparty,
                    cmd.amountMinor(),
                    normalizedCurrency,
                    CbdcEscrowSettlementState.INITIATED,
                    BigInteger.ZERO,
                    BigInteger.ZERO,
                    false,
                    cmd.actorSubject(),
                    null,
                    normalizedKey,
                    reqHash,
                    initAudit.auditId(),
                    UUID.randomUUID().toString(),
                    resolvedTrace,
                    now,
                    timeoutAt,
                    null,
                    null,
                    null,
                    null
            );

            // Transaction 1: INITIATED
            try {
                txSteps.createInitiatedEscrow(initial);
            } catch (CbdcTimeoutSweepBusinessException txEx) {
                auditDenied(cmd.actorSubject(), normalizedKey, normalizedWallet, txEx.code(), resolvedTrace);
                throw txEx;
            }

            // Transaction 2: INITIATED -> BOOKED (debits source wallet into escrow)
            CbdcAuditDecision bookAudit = auditWriter.recordIndependentAudit(
                    "BOOKED",
                    "ESCROW_SETTLEMENT_BOOKED",
                    cmd.actorSubject(),
                    normalizedKey,
                    normalizedWallet,
                    resolvedTrace
            );
            CbdcEscrowSettlement booked = txSteps.bookEscrow(normalizedKey, bookAudit.auditId());
            outcomeTag = "booked";
            meterRegistry.counter("cbdc.timeout.sweep.escrows", "outcome", "booked").increment();
            return new EscrowOutcome(booked, false);
        } finally {
            sample.stop(meterRegistry.timer("cbdc.timeout.sweep.latency", "outcome", outcomeTag));
        }
    }

    public CbdcEscrowSettlement finalizeSettlement(
            String settlementId,
            String actorSubject,
            String traceparent
    ) throws CbdcTimeoutSweepBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        CbdcEscrowSettlement existing = txSteps.getRequiredById(settlementId);
        try {
            CbdcAuditDecision audit = auditWriter.recordIndependentAudit(
                    "SETTLED",
                    "ESCROW_SETTLEMENT_FINALIZED",
                    actorSubject,
                    settlementId,
                    existing.sourceWalletId(),
                    resolvedTrace
            );
            CbdcEscrowSettlement settled = txSteps.finalizeBookedEscrow(settlementId, audit.auditId());
            meterRegistry.counter("cbdc.timeout.sweep.escrows", "outcome", "settled").increment();
            return settled;
        } catch (CbdcTimeoutSweepBusinessException ex) {
            auditDenied(actorSubject, settlementId, existing.sourceWalletId(), ex.code(), resolvedTrace);
            throw ex;
        }
    }

    public EscrowOutcome sweepBackTimedOut(
            String settlementId,
            String reason,
            String actorSubject,
            String traceparent
    ) throws CbdcTimeoutSweepBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        CbdcEscrowSettlement existing = txSteps.getRequiredById(settlementId);
        try {
            CbdcAuditDecision audit = auditWriter.recordIndependentAudit(
                    "SWEPT_BACK",
                    reason == null || reason.isBlank() ? "SETTLEMENT_TIMEOUT_EXPIRED" : reason,
                    actorSubject,
                    settlementId,
                    existing.sourceWalletId(),
                    resolvedTrace
            );
            var result = txSteps.sweepBackTimedOutEscrow(settlementId, reason, audit.auditId());
            meterRegistry.counter("cbdc.timeout.sweep.escrows",
                    "outcome", result.idempotentReplay() ? "sweep_replay" : "swept_back").increment();
            return new EscrowOutcome(result.settlement(), result.idempotentReplay());
        } catch (CbdcTimeoutSweepBusinessException ex) {
            auditDenied(actorSubject, settlementId, existing.sourceWalletId(), ex.code(), resolvedTrace);
            throw ex;
        }
    }

    public CbdcEscrowReconciliationReport sweepExpiredAndReconcile(
            int requestedLimit,
            String actorSubject,
            String traceparent
    ) throws CbdcTimeoutSweepBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        int boundedLimit = Math.min(Math.max(requestedLimit, 1), properties.getMaxBatchSize());
        Instant now = Instant.now(clock);
        List<CbdcEscrowSettlement> expired = txSteps.findExpiredBooked(now, boundedLimit);
        int sweptCount = 0;
        for (CbdcEscrowSettlement candidate : expired) {
            var outcome = sweepBackTimedOut(
                    candidate.settlementId(),
                    "BATCH_TIMEOUT_RECONCILIATION_SWEEP",
                    actorSubject,
                    resolvedTrace
            );
            if (!outcome.idempotentReplay()) {
                sweptCount += 1;
            }
        }
        return getReconciliationReport(null, null, boundedLimit, sweptCount);
    }

    public CbdcEscrowReconciliationReport getReconciliationReport(
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int requestedLimit,
            int sweptInRunCount
    ) {
        int boundedLimit = Math.min(Math.max(requestedLimit, 1), 100);
        Instant now = Instant.now(clock);
        List<CbdcEscrowSettlement> rows = txSteps.findRecentPage(cursorCreatedAt, cursorSettlementId, boundedLimit);

        long activeBooked = 0;
        long settled = 0;
        long sweptBack = 0;
        long expiredUnswept = 0;
        BigInteger totalEscrow = BigInteger.ZERO;
        BigInteger totalBooked = BigInteger.ZERO;
        BigInteger totalSettled = BigInteger.ZERO;
        BigInteger totalSweptBack = BigInteger.ZERO;

        for (CbdcEscrowSettlement row : rows) {
            totalEscrow = totalEscrow.add(row.amountMinor());
            switch (row.controlState()) {
                case BOOKED -> {
                    activeBooked += 1;
                    totalBooked = totalBooked.add(row.amountMinor());
                    if (row.isExpiredAt(now)) {
                        expiredUnswept += 1;
                    }
                }
                case SETTLED -> {
                    settled += 1;
                    totalSettled = totalSettled.add(row.amountMinor());
                }
                case REVERSED -> {
                    sweptBack += 1;
                    totalSweptBack = totalSweptBack.add(
                            row.sweptToWalletMinor().add(row.sweptToDepositMinor()));
                }
                case INITIATED -> {
                    totalBooked = totalBooked.add(row.amountMinor());
                }
            }
        }

        boolean balanced = totalEscrow.equals(totalBooked.add(totalSettled).add(totalSweptBack));
        return new CbdcEscrowReconciliationReport(
                now,
                sweptInRunCount,
                rows.size(),
                activeBooked,
                settled,
                sweptBack,
                expiredUnswept,
                totalEscrow,
                totalBooked,
                totalSettled,
                totalSweptBack,
                balanced,
                rows
        );
    }

    private Instant resolveTimeoutAt(
            Instant now,
            Long timeoutSeconds,
            Instant explicitTimeoutAt,
            String actor,
            String key,
            String walletId,
            String traceparent
    ) throws CbdcTimeoutSweepBusinessException {
        if (explicitTimeoutAt != null) {
            return explicitTimeoutAt;
        }
        long seconds = (timeoutSeconds == null) ? properties.getDefaultTimeoutSeconds() : timeoutSeconds;
        if (seconds <= 0 || seconds > properties.getMaxTimeoutSeconds()) {
            auditDenied(actor, key, walletId, "INVALID_TIMEOUT_SECONDS", traceparent);
            throw new CbdcTimeoutSweepBusinessException(
                    400,
                    "invalid_timeout_seconds",
                    "timeoutSeconds must be between 1 and " + properties.getMaxTimeoutSeconds()
            );
        }
        return now.plusSeconds(seconds);
    }

    private void assertFeatureEnabledAndInRollout(
            String key,
            String actor,
            String walletId,
            String traceparent
    ) throws CbdcTimeoutSweepBusinessException {
        if (!properties.isEnabled()) {
            auditDenied(actor, key, walletId, "FEATURE_DISABLED", traceparent);
            throw new CbdcTimeoutSweepBusinessException(
                    503,
                    "timeout_sweep_feature_disabled",
                    "CBDC settlement timeout sweep-back feature flag is disabled"
            );
        }
        int pct = properties.getRolloutPercent();
        if (pct <= 0 || (pct < 100 && Math.floorMod(key.hashCode(), 100) >= pct)) {
            auditDenied(actor, key, walletId, "ROLLOUT_GATED", traceparent);
            throw new CbdcTimeoutSweepBusinessException(
                    503,
                    "timeout_sweep_rollout_gated",
                    "CBDC settlement timeout sweep-back is outside active staged rollout percentage"
            );
        }
    }

    private void auditDenied(
            String actor,
            String settlementRef,
            String walletId,
            String reason,
            String traceparent
    ) {
        meterRegistry.counter("cbdc.timeout.sweep.escrows", "outcome", "denied").increment();
        auditWriter.recordIndependentAudit("DENIED", reason, actor, settlementRef, walletId, traceparent);
    }

    private static String normalizeIdempotencyKey(String rawKey) throws CbdcTimeoutSweepBusinessException {
        try {
            return CbdcTransferIdPolicy.normalize(rawKey);
        } catch (Exception ex) {
            throw new CbdcTimeoutSweepBusinessException(400, "invalid_idempotency_key", ex.getMessage());
        }
    }

    private static String requireText(String raw, String field) throws CbdcTimeoutSweepBusinessException {
        if (raw == null || raw.isBlank()) {
            throw new CbdcTimeoutSweepBusinessException(400, "invalid_" + field, field + " is required");
        }
        return raw.trim();
    }

    private static String computeHash(
            String walletId,
            String counterpartyRef,
            BigInteger amountMinor,
            String currency
    ) {
        String canonical = String.join("|", walletId, counterpartyRef, amountMinor.toString(), currency);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
