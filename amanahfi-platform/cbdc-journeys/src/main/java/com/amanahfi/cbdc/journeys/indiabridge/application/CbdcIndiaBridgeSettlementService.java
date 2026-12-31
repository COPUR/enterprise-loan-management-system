package com.amanahfi.cbdc.journeys.indiabridge.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeControlState;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeCorridor;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeFxQuote;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;
import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeGatewayPort;
import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeSanctionsPort;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config.CbdcIndiaBridgeProperties;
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
 * Application orchestrator for ELMS-64:
 * [DDH] Bilateral CBDC bridge proof of concept with India (roadmap).
 * Exercises FX quote issuance/validation, off-bridge compliance screening, and simulated ledger PvP settlement
 * end to end across distinct local transactions with automatic reversal compensation on bridge dispatch failure.
 */
@Service
public class CbdcIndiaBridgeSettlementService {

    private final CbdcIndiaBridgeProperties properties;
    private final CbdcIndiaBridgeTransactionalSteps txSteps;
    private final CbdcIndiaBridgeAuditWriter auditWriter;
    private final CbdcIndiaBridgeGatewayPort gatewayPort;
    private final CbdcIndiaBridgeSanctionsPort sanctionsPort;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CbdcIndiaBridgeSettlementService(
            CbdcIndiaBridgeProperties properties,
            CbdcIndiaBridgeTransactionalSteps txSteps,
            CbdcIndiaBridgeAuditWriter auditWriter,
            CbdcIndiaBridgeGatewayPort gatewayPort,
            CbdcIndiaBridgeSanctionsPort sanctionsPort,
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

    public record RequestQuoteCommand(
            String corridorId,
            BigInteger sourceAmountMinor,
            String sourceCurrency,
            String targetCurrency,
            String actorSubject,
            String traceparent
    ) {
    }

    public record InitiateSettlementCommand(
            String idempotencyKey,
            String corridorId,
            String partnerCentralBankCode,
            String participantBankCode,
            String sourceWalletId,
            String counterpartyDigitalRupeeRef,
            BigInteger sourceAmountMinor,
            String sourceCurrency,
            String targetCurrency,
            String quoteId,
            Long quotedFxRateBps,
            Instant quoteExpiresAt,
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
            CbdcIndiaBridgeSettlement settlement,
            boolean idempotentReplay
    ) {
    }

    public record CorridorPocView(
            String corridorId,
            String homeCentralBankCode,
            String partnerCentralBankCode,
            String sourceCurrency,
            String targetCurrency,
            long fxRateBps,
            long quoteTtlSeconds,
            boolean enabled,
            boolean dryRun,
            String pocStatus,
            boolean simulationPermitted,
            List<String> onboardedIndiaBanks
    ) {
    }

    public CorridorPocView getCorridorModel() {
        return new CorridorPocView(
                CbdcIndiaBridgeCorridor.CORRIDOR_UAE_IN,
                CbdcIndiaBridgeCorridor.HOME_CB_CBUAE,
                CbdcIndiaBridgeCorridor.PARTNER_CB_RBI,
                CbdcIndiaBridgeCorridor.CURRENCY_AED,
                CbdcIndiaBridgeCorridor.CURRENCY_INR,
                properties.getFxRateBps(),
                properties.getQuoteTtlSeconds(),
                properties.isEnabled(),
                properties.isDryRun(),
                properties.getPocStatus().name(),
                properties.isEnabled() && properties.getPocStatus().isSimulationPermitted(),
                properties.normalizedOnboardedBanks().stream().sorted().toList()
        );
    }

    public CbdcIndiaBridgeFxQuote requestFxQuote(RequestQuoteCommand cmd)
            throws CbdcIndiaBridgeBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        assertFeatureAndPocReady("quote", cmd.actorSubject(), null, resolvedTrace);

        CbdcIndiaBridgeCorridor corridor = CbdcIndiaBridgeCorridor.uaeToIndiaRbi(
                properties.getFxRateBps(),
                properties.normalizedOnboardedBanks()
        );
        corridor.validateCorridorAndCurrencies(
                cmd.corridorId(),
                CbdcIndiaBridgeCorridor.PARTNER_CB_RBI,
                cmd.sourceCurrency(),
                cmd.targetCurrency()
        );
        Instant now = Instant.now(clock);
        String quoteId = "fxq-uaein-" + UUID.randomUUID();
        CbdcIndiaBridgeFxQuote quote = corridor.issueFxQuote(
                quoteId,
                cmd.sourceAmountMinor(),
                now,
                properties.getQuoteTtlSeconds()
        );
        meterRegistry.counter("cbdc.india.bridge.quotes", "corridor", corridor.corridorId()).increment();
        return quote;
    }

    public SettlementOutcome initiateAndSettle(InitiateSettlementCommand cmd)
            throws CbdcIndiaBridgeBusinessException {
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcomeTag = "error";
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        try {
            String normalizedIdemKey = normalizeRequiredIdempotencyKey(cmd.idempotencyKey());
            String canonicalHash = computeRequestHash(cmd);

            // 1. Idempotency replay check before feature/rollout gates so settled/held replays stay deterministic
            Optional<CbdcIndiaBridgeSettlement> existing = txSteps.findExistingByIdempotencyKey(
                    CbdcIndiaBridgeCorridor.CORRIDOR_UAE_IN,
                    normalizedIdemKey
            );
            if (existing.isPresent()) {
                CbdcIndiaBridgeSettlement found = existing.get();
                if (!found.reqHash().equals(canonicalHash)) {
                    auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                            "IDEMPOTENCY_PAYLOAD_MISMATCH", resolvedTrace);
                    throw new CbdcIndiaBridgeBusinessException(
                            409,
                            "idempotency_conflict",
                            "Idempotency-Key already used with a different UAE-India CBDC bridge payload"
                    );
                }
                outcomeTag = "replay";
                meterRegistry.counter("cbdc.india.bridge.settlements", "outcome", "replay").increment();
                return new SettlementOutcome(found, true);
            }

            // 2. Kill switch, rollout percentage, and CBUAE-RBI PoC readiness checks
            assertFeatureAndPocReady(normalizedIdemKey, cmd.actorSubject(), cmd.sourceWalletId(), resolvedTrace);

            CbdcIndiaBridgeCorridor corridor = CbdcIndiaBridgeCorridor.uaeToIndiaRbi(
                    properties.getFxRateBps(),
                    properties.normalizedOnboardedBanks()
            );
            try {
                corridor.validateCorridorAndCurrencies(
                        cmd.corridorId(),
                        cmd.partnerCentralBankCode(),
                        cmd.sourceCurrency(),
                        cmd.targetCurrency()
                );
                corridor.assertCommercialBankOnboarded(cmd.participantBankCode());
            } catch (CbdcIndiaBridgeBusinessException validationEx) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                        validationEx.code() + ": " + validationEx.getMessage(), resolvedTrace);
                throw validationEx;
            }

            if (cmd.counterpartyDigitalRupeeRef() == null || cmd.counterpartyDigitalRupeeRef().isBlank()) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                        "MISSING_COUNTERPARTY_EINR_WALLET", resolvedTrace);
                throw new CbdcIndiaBridgeBusinessException(
                        400,
                        "invalid_counterparty_wallet",
                        "counterpartyDigitalRupeeRef is required"
                );
            }

            // 3. FX quote resolution & fail-closed validation
            Instant now = Instant.now(clock);
            CbdcIndiaBridgeFxQuote resolvedQuote;
            try {
                resolvedQuote = resolveAndValidateFxQuote(corridor, cmd, now);
            } catch (CbdcIndiaBridgeBusinessException quoteEx) {
                auditDenied(cmd.actorSubject(), normalizedIdemKey, cmd.sourceWalletId(),
                        quoteEx.code(), resolvedTrace);
                throw quoteEx;
            }

            // 4. Compliance & sanctions screening + HITL threshold check
            String normalizedBank = cmd.participantBankCode().trim().toUpperCase(Locale.ROOT);
            String normalizedCounterpartyRef = cmd.counterpartyDigitalRupeeRef().trim();
            CbdcIndiaBridgeSanctionsPort.ScreeningOutcome screening =
                    sanctionsPort.screen(normalizedBank, normalizedCounterpartyRef);
            boolean aboveThreshold = cmd.sourceAmountMinor()
                    .compareTo(BigInteger.valueOf(properties.getHitlAmountThresholdMinor())) > 0;
            boolean holdForReview = screening.hit() || aboveThreshold;
            String complianceStatus = screening.hit()
                    ? "SANCTIONS_HIT"
                    : (aboveThreshold ? "HELD_REVIEW" : "CLEARED");
            String holdReason = screening.hit()
                    ? "SANCTIONS_HIT:" + screening.reason()
                    : (aboveThreshold ? "AMOUNT_EXCEEDS_HITL_THRESHOLD" : null);

            String settlementId = normalizedIdemKey;
            String executionId = "exec-indiabridge-" + UUID.randomUUID();
            CbdcAuditDecision initAudit = auditWriter.recordIndependentAudit(
                    holdForReview ? "HELD_PENDING_REVIEW" : "INITIATED",
                    holdForReview ? holdReason : "INDIA_BRIDGE_INITIATED",
                    cmd.actorSubject(),
                    settlementId,
                    cmd.sourceWalletId(),
                    resolvedTrace
            );

            CbdcIndiaBridgeSettlement initial = new CbdcIndiaBridgeSettlement(
                    settlementId,
                    executionId,
                    corridor.corridorId(),
                    corridor.partnerCentralBankCode(),
                    normalizedBank,
                    cmd.sourceWalletId().trim(),
                    normalizedCounterpartyRef,
                    corridor.sourceCurrency(),
                    corridor.targetCurrency(),
                    cmd.sourceAmountMinor(),
                    resolvedQuote.quoteId(),
                    resolvedQuote.fxRateBps(),
                    resolvedQuote.targetAmountMinor(),
                    complianceStatus,
                    properties.getPocStatus().name(),
                    CbdcIndiaBridgeControlState.INITIATED,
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
            CbdcIndiaBridgeSettlement initiated;
            try {
                initiated = txSteps.createInitiatedControlRecord(initial, holdForReview);
            } catch (CbdcIndiaBridgeBusinessException txEx) {
                auditDenied(cmd.actorSubject(), settlementId, cmd.sourceWalletId(), txEx.code(), resolvedTrace);
                throw txEx;
            }

            if (holdForReview) {
                outcomeTag = "held_hitl";
                meterRegistry.counter("cbdc.india.bridge.settlements", "outcome", "held_hitl").increment();
                return new SettlementOutcome(initiated, false);
            }

            // Execute booking -> off-tx RBI bridge PvP dispatch -> settlement (or automatic saga compensation)
            CbdcIndiaBridgeSettlement completed = executeBookDispatchAndSettle(
                    initiated.settlementId(),
                    null,
                    cmd.actorSubject(),
                    resolvedTrace
            );
            outcomeTag = "settled";
            meterRegistry.counter("cbdc.india.bridge.settlements", "outcome", "settled").increment();
            return new SettlementOutcome(completed, false);
        } finally {
            sample.stop(meterRegistry.timer("cbdc.india.bridge.latency", "outcome", outcomeTag));
        }
    }

    public CbdcIndiaBridgeSettlement reviewHeldSettlement(ReviewSettlementCommand cmd)
            throws CbdcIndiaBridgeBusinessException {
        String resolvedTrace = CbdcTraceparentSupport.normalizeOrGenerate(cmd.traceparent());
        CbdcIndiaBridgeSettlement current = txSteps.getRequiredById(cmd.settlementId());

        if (current.initiatedBy().equals(cmd.complianceOfficerSubject())) {
            auditDenied(cmd.complianceOfficerSubject(), current.settlementId(), current.sourceWalletId(),
                    "MAKER_CHECKER_SOD_VIOLATION", resolvedTrace);
            throw new CbdcIndiaBridgeBusinessException(
                    403,
                    "forbidden",
                    "Maker-checker Separation of Duties violation: initiating operator cannot review own UAE-India bridge settlement"
            );
        }

        if (current.controlState() != CbdcIndiaBridgeControlState.INITIATED) {
            throw new CbdcIndiaBridgeBusinessException(
                    409,
                    "india_bridge_illegal_state_transition",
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
            meterRegistry.counter("cbdc.india.bridge.settlements", "outcome", "rejected").increment();
            return txSteps.compensateOrRejectToReversed(
                    current.settlementId(),
                    cmd.complianceOfficerSubject(),
                    reason,
                    rejectAudit.auditId()
            );
        }

        if (!"APPROVE".equals(normalizedDecision) && !"APPROVED".equals(normalizedDecision)) {
            throw new CbdcIndiaBridgeBusinessException(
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

    public CbdcIndiaBridgeSettlement getSettlement(String settlementId)
            throws CbdcIndiaBridgeBusinessException {
        return txSteps.getRequiredById(settlementId);
    }

    public List<CbdcIndiaBridgeSettlement> listByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    ) throws CbdcIndiaBridgeBusinessException {
        if (corridorId == null
                || !CbdcIndiaBridgeCorridor.CORRIDOR_UAE_IN.equals(
                corridorId.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_corridor_unsupported",
                    "Unsupported UAE-India bilateral CBDC corridor: " + corridorId
            );
        }
        int boundedLimit = Math.min(Math.max(limit, 1), 100);
        return txSteps.listPageByCorridor(
                CbdcIndiaBridgeCorridor.CORRIDOR_UAE_IN,
                cursorCreatedAt,
                cursorSettlementId,
                boundedLimit
        );
    }

    private CbdcIndiaBridgeFxQuote resolveAndValidateFxQuote(
            CbdcIndiaBridgeCorridor corridor,
            InitiateSettlementCommand cmd,
            Instant now
    ) throws CbdcIndiaBridgeBusinessException {
        if (cmd.quoteId() == null || cmd.quoteId().isBlank()) {
            return corridor.issueFxQuote(
                    "fxq-auto-" + UUID.randomUUID(),
                    cmd.sourceAmountMinor(),
                    now,
                    properties.getQuoteTtlSeconds()
            );
        }
        long rateBps = cmd.quotedFxRateBps() != null ? cmd.quotedFxRateBps() : corridor.fxRateBps();
        if (rateBps != corridor.fxRateBps()) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_fx_rate_mismatch",
                    "Quoted FX rate (" + rateBps + " bps) does not match corridor PoC FX rate (" + corridor.fxRateBps() + " bps)"
            );
        }
        Instant expiresAt = cmd.quoteExpiresAt() != null
                ? cmd.quoteExpiresAt()
                : now.plusSeconds(properties.getQuoteTtlSeconds());
        BigInteger targetInrMinor = corridor.convertAedToInrMinor(cmd.sourceAmountMinor());
        CbdcIndiaBridgeFxQuote quote = new CbdcIndiaBridgeFxQuote(
                cmd.quoteId().trim(),
                corridor.corridorId(),
                corridor.sourceCurrency(),
                corridor.targetCurrency(),
                cmd.sourceAmountMinor(),
                rateBps,
                targetInrMinor,
                now,
                expiresAt
        );
        quote.assertValidFor(cmd.sourceAmountMinor(), now);
        return quote;
    }

    private CbdcIndiaBridgeSettlement executeBookDispatchAndSettle(
            String settlementId,
            String reviewerSubject,
            String actorSubject,
            String traceparent
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcAuditDecision bookAudit = auditWriter.recordIndependentAudit(
                "BOOKED",
                "INDIA_BRIDGE_SOURCE_DEBIT_BOOKED",
                actorSubject,
                settlementId,
                settlementId,
                traceparent
        );
        // Transaction 2: INITIATED -> BOOKED (debits AED wallet under PESSIMISTIC_WRITE & commits)
        CbdcIndiaBridgeSettlement booked = txSteps.bookSettlement(
                settlementId,
                reviewerSubject,
                bookAudit.auditId()
        );

        // Outside any DB transaction: call simulated RBI bilateral CBDC bridge PvP gateway
        CbdcIndiaBridgeGatewayPort.GatewayDispatchReceipt receipt;
        try {
            receipt = gatewayPort.dispatchPvpSettlement(
                    new CbdcIndiaBridgeGatewayPort.GatewayDispatchRequest(
                            booked.settlementId(),
                            booked.corridorId(),
                            booked.partnerCentralBankCode(),
                            booked.participantBankCode(),
                            booked.sourceWalletId(),
                            booked.counterpartyDigitalRupeeRef(),
                            booked.sourceAmountMinor(),
                            booked.sourceCurrency(),
                            booked.quoteId(),
                            booked.targetAmountMinor(),
                            booked.targetCurrency(),
                            booked.fxRateBps(),
                            traceparent
                    )
            );
        } catch (CbdcIndiaBridgeBusinessException gatewayEx) {
            // Saga compensation Transaction 3b: BOOKED -> REVERSED (refunds AED wallet atomically)
            CbdcAuditDecision revAudit = auditWriter.recordIndependentAudit(
                    "REVERSED",
                    "BRIDGE_COMPENSATION:" + gatewayEx.code(),
                    actorSubject,
                    booked.settlementId(),
                    booked.sourceWalletId(),
                    traceparent
            );
            txSteps.compensateOrRejectToReversed(
                    booked.settlementId(),
                    actorSubject,
                    "BRIDGE_DISPATCH_FAILED:" + gatewayEx.code(),
                    revAudit.auditId()
            );
            meterRegistry.counter("cbdc.india.bridge.settlements", "outcome", "compensated").increment();
            throw gatewayEx;
        }

        // Transaction 3a: BOOKED -> SETTLED (records RBI bridge ref & writes transactional outbox event)
        CbdcAuditDecision settleAudit = auditWriter.recordIndependentAudit(
                "SETTLED",
                "INDIA_BRIDGE_PVP_SETTLED:" + receipt.rbiBridgeRef(),
                actorSubject,
                booked.settlementId(),
                booked.sourceWalletId(),
                traceparent
        );
        return txSteps.markSettled(
                booked.settlementId(),
                receipt.rbiBridgeRef(),
                settleAudit.auditId()
        );
    }

    private void assertFeatureAndPocReady(
            String keyForRollout,
            String actorSubject,
            String sourceWalletId,
            String traceparent
    ) throws CbdcIndiaBridgeBusinessException {
        if (!properties.isEnabled()) {
            auditDenied(actorSubject, keyForRollout, sourceWalletId, "INDIA_BRIDGE_KILL_SWITCH_DISABLED", traceparent);
            throw new CbdcIndiaBridgeBusinessException(
                    503,
                    "india_bridge_corridor_disabled",
                    "UAE-India bilateral CBDC bridge PoC feature flag is disabled (kill switch active)"
            );
        }
        int rollout = properties.getRolloutPercent();
        if (rollout <= 0 || (rollout < 100 && Math.floorMod(keyForRollout.hashCode(), 100) >= rollout)) {
            auditDenied(actorSubject, keyForRollout, sourceWalletId, "INDIA_BRIDGE_OUTSIDE_ROLLOUT_STAGE", traceparent);
            throw new CbdcIndiaBridgeBusinessException(
                    503,
                    "india_bridge_rollout_excluded",
                    "Request is outside active staged rollout window for UAE-India CBDC bridge PoC"
            );
        }
        try {
            properties.getPocStatus().assertSimulationPermitted();
        } catch (CbdcIndiaBridgeBusinessException govEx) {
            auditDenied(actorSubject, keyForRollout, sourceWalletId, govEx.code(), traceparent);
            throw govEx;
        }
        if (!properties.isDryRun() && !properties.hasValidLiveTransportConfig()) {
            auditDenied(actorSubject, keyForRollout, sourceWalletId, "INDIA_BRIDGE_LIVE_MTLS_UNCONFIGURED", traceparent);
            throw new CbdcIndiaBridgeBusinessException(
                    503,
                    "india_bridge_live_mtls_required",
                    "Live UAE-India bilateral CBDC bridge transport requires HTTPS corridorBaseUrl and mTLS"
            );
        }
    }

    private void auditDenied(
            String actorSubject,
            String settlementOrKey,
            String walletId,
            String reason,
            String traceparent
    ) {
        auditWriter.recordIndependentAudit(
                "DENIED",
                reason,
                actorSubject,
                settlementOrKey,
                walletId,
                traceparent
        );
    }

    private static String normalizeRequiredIdempotencyKey(String rawKey)
            throws CbdcIndiaBridgeBusinessException {
        try {
            return CbdcTransferIdPolicy.normalize(rawKey);
        } catch (Exception ex) {
            throw new CbdcIndiaBridgeBusinessException(
                    400,
                    "invalid_idempotency_key",
                    "Idempotency-Key is required and must contain safe printable characters"
            );
        }
    }

    private static String computeRequestHash(InitiateSettlementCommand cmd) {
        String canonical = String.join("|",
                safeUpper(cmd.corridorId()),
                safeUpper(cmd.partnerCentralBankCode()),
                safeUpper(cmd.participantBankCode()),
                safeTrim(cmd.sourceWalletId()),
                safeTrim(cmd.counterpartyDigitalRupeeRef()),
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

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String safeUpper(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }
}
