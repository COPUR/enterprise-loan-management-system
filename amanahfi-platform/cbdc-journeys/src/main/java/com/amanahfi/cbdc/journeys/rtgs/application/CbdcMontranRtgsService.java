package com.amanahfi.cbdc.journeys.rtgs.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsControlState;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsLiquidityRail;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsOperationType;
import com.amanahfi.cbdc.journeys.rtgs.domain.port.out.CbdcMontranRtgsGatewayPort;
import com.amanahfi.cbdc.journeys.rtgs.infrastructure.config.CbdcMontranRtgsProperties;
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
 * Application orchestrator for ELMS-103:
 * [DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming).
 */
@Service
public class CbdcMontranRtgsService {

    private final CbdcMontranRtgsProperties properties;
    private final CbdcMontranRtgsTransactionalSteps txSteps;
    private final CbdcMontranRtgsAuditWriter auditWriter;
    private final CbdcMontranRtgsGatewayPort gatewayPort;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CbdcMontranRtgsService(
            CbdcMontranRtgsProperties properties,
            CbdcMontranRtgsTransactionalSteps txSteps,
            CbdcMontranRtgsAuditWriter auditWriter,
            CbdcMontranRtgsGatewayPort gatewayPort,
            Clock clock,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.properties = properties;
        this.txSteps = txSteps;
        this.auditWriter = auditWriter;
        this.gatewayPort = gatewayPort;
        this.clock = clock;
        this.meterRegistry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
    }

    public record SubmitRtgsInstructionCommand(
            String idempotencyKey,
            String platformCode,
            String operationType,
            String lfiBicCode,
            String cbdcWalletId,
            String rtgsReserveAccountRef,
            BigInteger amountMinor,
            String currency,
            String actorSubject,
            String traceparent
    ) {
    }

    public record ReviewRtgsInstructionCommand(
            String instructionId,
            String decision,
            String reason,
            String checkerSubject,
            String traceparent
    ) {
    }

    public record RtgsInstructionOutcome(
            CbdcRtgsInstruction instruction,
            boolean idempotentReplay
    ) {
    }

    public record RtgsReadinessView(
            String platformCode,
            String centralBankCode,
            String currency,
            String iso20022MessageType,
            boolean enabled,
            boolean dryRun,
            String readinessStatus,
            boolean operationsPermitted,
            long maxSingleOperationMinor,
            long dualControlThresholdMinor,
            List<String> onboardedLfiBics
    ) {
    }

    public RtgsReadinessView getReadinessView() {
        return new RtgsReadinessView(
                CbdcRtgsLiquidityRail.PLATFORM_CBUAE_MONTRAN,
                CbdcRtgsLiquidityRail.CENTRAL_BANK_CBUAE,
                CbdcRtgsLiquidityRail.CURRENCY_AED,
                CbdcRtgsLiquidityRail.ISO_PACS_009,
                properties.isEnabled(),
                properties.isDryRun(),
                properties.getReadinessStatus().name(),
                properties.isEnabled() && properties.getReadinessStatus().isOperationPermitted(),
                properties.getMaxSingleOperationMinor(),
                properties.getDualControlThresholdMinor(),
                properties.normalizedOnboardedLfiBics().stream().sorted().toList()
        );
    }

    public RtgsInstructionOutcome submitInstruction(SubmitRtgsInstructionCommand cmd)
            throws CbdcRtgsBusinessException {
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcomeTag = "error";
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        try {
            String normalizedIdemKey = normalizeRequiredIdempotencyKey(cmd.idempotencyKey());
            String canonicalHash = computeRequestHash(cmd);

            // 1. Idempotency replay check before feature/rollout gates
            Optional<CbdcRtgsInstruction> existing = txSteps.findExistingByIdempotencyKey(
                    CbdcRtgsLiquidityRail.PLATFORM_CBUAE_MONTRAN,
                    normalizedIdemKey
            );
            if (existing.isPresent()) {
                CbdcRtgsInstruction found = existing.get();
                if (!found.reqHash().equals(canonicalHash)) {
                    auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.cbdcWalletId(),
                            "IDEMPOTENCY_PAYLOAD_MISMATCH", resolvedTrace);
                    throw new CbdcRtgsBusinessException(
                            409,
                            "idempotency_conflict",
                            "Idempotency-Key already used with a different Montran RTGS instruction payload"
                    );
                }
                outcomeTag = "replay";
                meterRegistry.counter("cbdc.rtgs.montran.instructions", "outcome", "replay").increment();
                return new RtgsInstructionOutcome(found, true);
            }

            // 2. Kill switch, rollout stage, and upcoming Montran spec readiness checks
            assertFeatureAndReadinessActive(normalizedIdemKey, cmd.actorSubject(), cmd.cbdcWalletId(), resolvedTrace);

            CbdcRtgsOperationType opType;
            CbdcRtgsLiquidityRail rail = CbdcRtgsLiquidityRail.cbuaeMontran(
                    properties.maxSingleOperationMinorAsBigInteger(),
                    properties.normalizedOnboardedLfiBics()
            );
            try {
                opType = CbdcRtgsOperationType.parse(cmd.operationType());
                rail.validatePlatformAndCurrency(cmd.platformCode(), cmd.currency());
                rail.assertLfiOnboarded(cmd.lfiBicCode());
                rail.validateAmount(cmd.amountMinor());
            } catch (CbdcRtgsBusinessException validationEx) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.cbdcWalletId(),
                        validationEx.code() + ": " + validationEx.getMessage(), resolvedTrace);
                throw validationEx;
            }

            if (cmd.rtgsReserveAccountRef() == null || cmd.rtgsReserveAccountRef().isBlank()) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.cbdcWalletId(),
                        "MISSING_RTGS_RESERVE_ACCOUNT", resolvedTrace);
                throw new CbdcRtgsBusinessException(
                        400,
                        "invalid_rtgs_reserve_account",
                        "rtgsReserveAccountRef is required"
                );
            }

            boolean holdForDualControl = cmd.amountMinor()
                    .compareTo(BigInteger.valueOf(properties.getDualControlThresholdMinor())) > 0;
            String holdReason = holdForDualControl ? "AMOUNT_EXCEEDS_DUAL_CONTROL_THRESHOLD" : null;

            String instructionId = normalizedIdemKey;
            String executionId = "exec-rtgs-" + UUID.randomUUID();
            Instant now = Instant.now(clock);
            CbdcAuditDecision initAudit = auditWriter.recordIndependentAudit(
                    holdForDualControl ? "HELD_DUAL_CONTROL" : "INITIATED",
                    holdForDualControl ? holdReason : "MONTRAN_RTGS_" + opType.name() + "_INITIATED",
                    cmd.actorSubject(),
                    instructionId,
                    cmd.cbdcWalletId(),
                    resolvedTrace
            );

            CbdcRtgsInstruction initial = new CbdcRtgsInstruction(
                    instructionId,
                    executionId,
                    rail.platformCode(),
                    opType,
                    cmd.lfiBicCode().trim().toUpperCase(Locale.ROOT),
                    cmd.cbdcWalletId().trim(),
                    cmd.rtgsReserveAccountRef().trim(),
                    rail.currency(),
                    cmd.amountMinor(),
                    properties.getReadinessStatus().name(),
                    CbdcRtgsControlState.INITIATED,
                    properties.isDryRun(),
                    null,
                    rail.iso20022MessageType(),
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

            CbdcRtgsInstruction initiated;
            try {
                initiated = txSteps.createInitiatedControlRecord(initial, holdForDualControl);
            } catch (CbdcRtgsBusinessException txEx) {
                auditDenied(cmd.actorSubject(), instructionId, cmd.cbdcWalletId(), txEx.code(), resolvedTrace);
                throw txEx;
            }

            if (holdForDualControl) {
                outcomeTag = "held_dual_control";
                meterRegistry.counter("cbdc.rtgs.montran.instructions", "outcome", "held_dual_control").increment();
                return new RtgsInstructionOutcome(initiated, false);
            }

            CbdcRtgsInstruction settled = executeBookDispatchAndSettle(
                    initiated.instructionId(),
                    null,
                    cmd.actorSubject(),
                    resolvedTrace
            );
            outcomeTag = "settled";
            meterRegistry.counter("cbdc.rtgs.montran.instructions", "outcome", "settled").increment();
            return new RtgsInstructionOutcome(settled, false);
        } finally {
            sample.stop(meterRegistry.timer("cbdc.rtgs.montran.latency", "outcome", outcomeTag));
        }
    }

    public CbdcRtgsInstruction reviewHeldInstruction(ReviewRtgsInstructionCommand cmd)
            throws CbdcRtgsBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        CbdcRtgsInstruction current = txSteps.getRequiredById(cmd.instructionId());

        if (current.initiatedBy().equals(cmd.checkerSubject())) {
            auditDenied(cmd.checkerSubject(), current.instructionId(), current.cbdcWalletId(),
                    "MAKER_CHECKER_SOD_VIOLATION", resolvedTrace);
            throw new CbdcRtgsBusinessException(
                    403,
                    "forbidden",
                    "Maker-checker Separation of Duties violation: initiating operator cannot approve own Montran RTGS instruction"
            );
        }

        if (current.controlState() != CbdcRtgsControlState.INITIATED) {
            throw new CbdcRtgsBusinessException(
                    409,
                    "rtgs_illegal_state_transition",
                    "Only INITIATED dual-control RTGS instructions can be reviewed; current state: " + current.controlState()
            );
        }

        String normalizedDecision = cmd.decision() == null ? "" : cmd.decision().trim().toUpperCase(Locale.ROOT);
        if ("REJECT".equals(normalizedDecision) || "REJECTED".equals(normalizedDecision)) {
            String reason = (cmd.reason() == null || cmd.reason().isBlank())
                    ? "DUAL_CONTROL_REJECTED"
                    : cmd.reason().trim();
            CbdcAuditDecision rejectAudit = auditWriter.recordIndependentAudit(
                    "REVERSED",
                    reason,
                    cmd.checkerSubject(),
                    current.instructionId(),
                    current.cbdcWalletId(),
                    resolvedTrace
            );
            meterRegistry.counter("cbdc.rtgs.montran.instructions", "outcome", "rejected").increment();
            return txSteps.compensateOrRejectToReversed(
                    current.instructionId(),
                    cmd.checkerSubject(),
                    reason,
                    rejectAudit.auditId()
            );
        }

        if (!"APPROVE".equals(normalizedDecision) && !"APPROVED".equals(normalizedDecision)) {
            throw new CbdcRtgsBusinessException(
                    400,
                    "invalid_review_decision",
                    "Review decision must be APPROVE or REJECT"
            );
        }

        return executeBookDispatchAndSettle(
                current.instructionId(),
                cmd.checkerSubject(),
                cmd.checkerSubject(),
                resolvedTrace
        );
    }

    public CbdcRtgsInstruction getInstruction(String instructionId) throws CbdcRtgsBusinessException {
        return txSteps.getRequiredById(instructionId);
    }

    public List<CbdcRtgsInstruction> listByPlatform(
            String platformCode,
            Instant cursorCreatedAt,
            String cursorInstructionId,
            int limit
    ) throws CbdcRtgsBusinessException {
        if (platformCode == null
                || !CbdcRtgsLiquidityRail.PLATFORM_CBUAE_MONTRAN.equals(
                platformCode.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "rtgs_platform_unsupported",
                    "Unsupported RTGS platform: " + platformCode
            );
        }
        int boundedLimit = Math.min(Math.max(limit, 1), 100);
        return txSteps.listPageByPlatform(
                CbdcRtgsLiquidityRail.PLATFORM_CBUAE_MONTRAN,
                cursorCreatedAt,
                cursorInstructionId,
                boundedLimit
        );
    }

    private CbdcRtgsInstruction executeBookDispatchAndSettle(
            String instructionId,
            String checkerSubject,
            String actorSubject,
            String traceparent
    ) throws CbdcRtgsBusinessException {
        CbdcAuditDecision bookAudit = auditWriter.recordIndependentAudit(
                "BOOKED",
                "MONTRAN_RTGS_BOOKED",
                actorSubject,
                instructionId,
                instructionId,
                traceparent
        );
        CbdcRtgsInstruction booked = txSteps.bookInstruction(
                instructionId,
                checkerSubject,
                bookAudit.auditId()
        );

        // Off-transaction call to Montran RTGS readiness gateway
        CbdcMontranRtgsGatewayPort.RtgsDispatchReceipt receipt;
        try {
            receipt = gatewayPort.dispatchInstruction(
                    new CbdcMontranRtgsGatewayPort.RtgsDispatchRequest(
                            booked.instructionId(),
                            booked.platformCode(),
                            booked.operationType(),
                            booked.lfiBicCode(),
                            booked.cbdcWalletId(),
                            booked.rtgsReserveAccountRef(),
                            booked.amountMinor(),
                            booked.currency(),
                            traceparent
                    )
            );
        } catch (CbdcRtgsBusinessException gatewayEx) {
            CbdcAuditDecision revAudit = auditWriter.recordIndependentAudit(
                    "REVERSED",
                    "RTGS_COMPENSATION:" + gatewayEx.code(),
                    actorSubject,
                    booked.instructionId(),
                    booked.cbdcWalletId(),
                    traceparent
            );
            txSteps.compensateOrRejectToReversed(
                    booked.instructionId(),
                    actorSubject,
                    "RTGS_DISPATCH_FAILED:" + gatewayEx.code(),
                    revAudit.auditId()
            );
            meterRegistry.counter("cbdc.rtgs.montran.instructions", "outcome", "compensated").increment();
            throw gatewayEx;
        }

        CbdcAuditDecision settleAudit = auditWriter.recordIndependentAudit(
                "SETTLED",
                "MONTRAN_RTGS_SETTLED:" + receipt.montranUetr(),
                actorSubject,
                booked.instructionId(),
                booked.cbdcWalletId(),
                traceparent
        );
        return txSteps.markSettled(
                booked.instructionId(),
                receipt.montranUetr(),
                receipt.iso20022MessageType(),
                settleAudit.auditId()
        );
    }

    private void assertFeatureAndReadinessActive(
            String keyForRollout,
            String actorSubject,
            String walletId,
            String traceparent
    ) throws CbdcRtgsBusinessException {
        if (!properties.isEnabled()) {
            auditDenied(actorSubject, keyForRollout, walletId, "MONTRAN_RTGS_KILL_SWITCH_DISABLED", traceparent);
            throw new CbdcRtgsBusinessException(
                    503,
                    "rtgs_montran_disabled",
                    "CBUAE Montran RTGS readiness feature flag is disabled (kill switch active)"
            );
        }
        int rollout = properties.getRolloutPercent();
        if (rollout <= 0 || (rollout < 100 && Math.floorMod(keyForRollout.hashCode(), 100) >= rollout)) {
            auditDenied(actorSubject, keyForRollout, walletId, "MONTRAN_RTGS_OUTSIDE_ROLLOUT_STAGE", traceparent);
            throw new CbdcRtgsBusinessException(
                    503,
                    "rtgs_montran_rollout_excluded",
                    "Request is outside active staged rollout window for Montran RTGS readiness"
            );
        }
        try {
            properties.getReadinessStatus().assertOperationPermitted();
        } catch (CbdcRtgsBusinessException govEx) {
            auditDenied(actorSubject, keyForRollout, walletId, govEx.code(), traceparent);
            throw govEx;
        }
        if (!properties.isDryRun() && !properties.hasValidLiveTransportConfig()) {
            auditDenied(actorSubject, keyForRollout, walletId, "MONTRAN_RTGS_LIVE_MTLS_UNCONFIGURED", traceparent);
            throw new CbdcRtgsBusinessException(
                    503,
                    "rtgs_montran_live_mtls_required",
                    "Live CBUAE Montran RTGS transport requires HTTPS rtgsBaseUrl and mTLS"
            );
        }
    }

    private void auditDenied(
            String actorSubject,
            String instructionOrKey,
            String walletId,
            String reason,
            String traceparent
    ) {
        auditWriter.recordIndependentAudit(
                "DENIED",
                reason,
                actorSubject,
                instructionOrKey,
                walletId,
                traceparent
        );
    }

    private static String normalizeRequiredIdempotencyKey(String rawKey) throws CbdcRtgsBusinessException {
        try {
            return CbdcTransferIdPolicy.normalize(rawKey);
        } catch (Exception ex) {
            throw new CbdcRtgsBusinessException(
                    400,
                    "invalid_idempotency_key",
                    "Idempotency-Key is required and must contain safe printable characters"
            );
        }
    }

    private static String computeRequestHash(SubmitRtgsInstructionCommand cmd) {
        String canonical = String.join("|",
                safeUpper(cmd.platformCode()),
                safeUpper(cmd.operationType()),
                safeUpper(cmd.lfiBicCode()),
                safeTrim(cmd.cbdcWalletId()),
                safeTrim(cmd.rtgsReserveAccountRef()),
                cmd.amountMinor() == null ? "null" : cmd.amountMinor().toString(),
                safeUpper(cmd.currency())
        );
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String safeUpper(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }
}
