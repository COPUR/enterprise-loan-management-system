package com.amanahfi.cbdc.journeys.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.AuditAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.GovernanceSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.HitlAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.OperationalHealthSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.SupplySummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.TransferAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.TransferSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.WalletAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.WalletTierSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDisbursementMode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcFreezeDecisionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIdempotencyRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransferResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyExecutionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransferResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPaymentRail;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletFundingResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletSweepResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTierUpgradeResult;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcHitlApprovalRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIdempotencyRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIncomingTransferRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJourneyMandateRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcKycRecordRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcP2pTransferRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFundRateLimiter;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcTierLimitsProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

@Service
public class CbdcJourneyService {

    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);
    private static final Duration HITL_DEFAULT_TTL = Duration.ofMinutes(15);
    private static final String CE_SOURCE = "/amanahfi/cbdc/journeys";

    private final CbdcJourneyMandateRepository mandateRepository;
    private final CbdcKycRecordRepository kycRecordRepository;
    private final CbdcLedgerWalletRepository walletRepository;
    private final CbdcDepositAccountRepository depositAccountRepository;
    private final CbdcLedgerEntryRepository ledgerEntryRepository;
    private final CbdcHitlApprovalRepository hitlRepository;
    private final CbdcAuditDecisionRepository auditRepository;
    private final CbdcIdempotencyRepository idempotencyRepository;
    private final CbdcIncomingTransferRepository incomingTransferRepository;
    private final CbdcP2pTransferRepository p2pTransferRepository;
    private final CbdcOutboxRepository outboxRepository;
    private final CbdcTierLimitsProperties tierLimitsProperties;
    private final CbdcFundRateLimiter fundRateLimiter;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private TransactionTemplate transactionTemplate;

    @Autowired(required = false)
    void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionTemplate = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    @Autowired
    public CbdcJourneyService(
            CbdcJourneyMandateRepository mandateRepository,
            CbdcKycRecordRepository kycRecordRepository,
            CbdcLedgerWalletRepository walletRepository,
            CbdcDepositAccountRepository depositAccountRepository,
            CbdcLedgerEntryRepository ledgerEntryRepository,
            CbdcHitlApprovalRepository hitlRepository,
            CbdcAuditDecisionRepository auditRepository,
            CbdcIdempotencyRepository idempotencyRepository,
            CbdcIncomingTransferRepository incomingTransferRepository,
            CbdcP2pTransferRepository p2pTransferRepository,
            CbdcOutboxRepository outboxRepository,
            CbdcTierLimitsProperties tierLimitsProperties,
            CbdcFundRateLimiter fundRateLimiter,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.mandateRepository = mandateRepository;
        this.kycRecordRepository = kycRecordRepository;
        this.walletRepository = walletRepository;
        this.depositAccountRepository = depositAccountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.hitlRepository = hitlRepository;
        this.auditRepository = auditRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.incomingTransferRepository = incomingTransferRepository;
        this.p2pTransferRepository = p2pTransferRepository;
        this.outboxRepository = outboxRepository;
        this.tierLimitsProperties = tierLimitsProperties;
        this.fundRateLimiter = fundRateLimiter;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyMandate createMandate(
            String callerSubject,
            String agentId,
            String holderWalletId,
            String currency,
            BigInteger perTxCapMinor,
            BigInteger dailyCapMinor,
            BigInteger hitlThresholdMinor,
            Set<CbdcJourneyCode> allowedJourneys,
            Set<String> allowedCounterparties,
            Set<String> allowedCorridors,
            Instant expiresAt,
            String idempotencyKey,
            String traceparent
    ) {
        if (callerSubject == null || !callerSubject.equals(agentId)) {
            throw new CbdcJourneyException(403, "principal_agent_mismatch",
                    "Authenticated principal subject must match mandate agentId");
        }
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normalizedCurrency = currency.toUpperCase();
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("agentId", agentId);
        canonical.put("holderWalletId", holderWalletId);
        canonical.put("currency", normalizedCurrency);
        canonical.put("perTxCapMinor", perTxCapMinor.toString());
        canonical.put("dailyCapMinor", dailyCapMinor.toString());
        canonical.put("hitlThresholdMinor", hitlThresholdMinor.toString());
        canonical.put("allowedJourneys", allowedJourneys.stream().map(CbdcJourneyCode::wireCode).sorted().toList());
        canonical.put("allowedCounterparties", allowedCounterparties.stream().sorted().toList());
        canonical.put("allowedCorridors", allowedCorridors.stream().sorted().toList());
        canonical.put("expiresAt", expiresAt.toString());
        String reqHash = canonicalHash(canonical);
        Optional<String> replayId = checkIdempotencyId("CREATE_MANDATE:" + callerSubject, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return getMandate(replayId.get(), callerSubject);
        }
        if (dailyCapMinor.compareTo(perTxCapMinor) < 0) {
            throw new CbdcJourneyException(400, "invalid_caps", "dailyCapMinor must be >= perTxCapMinor");
        }
        CbdcJourneyMandate mandate = new CbdcJourneyMandate(
                "mandate-" + UUID.randomUUID().toString().substring(0, 12),
                agentId,
                holderWalletId,
                CbdcJourneyMandate.Status.ACTIVE,
                normalizedCurrency,
                perTxCapMinor,
                dailyCapMinor,
                BigInteger.ZERO,
                now.atZone(ZoneOffset.UTC).toLocalDate(),
                hitlThresholdMinor,
                allowedJourneys,
                allowedCounterparties,
                allowedCorridors,
                expiresAt,
                null,
                null,
                null
        );
        CbdcJourneyMandate saved = mandateRepository.save(mandate);
        recordAudit(CbdcJourneyCode.MANDATE, "APPROVED", "Mandate registered", agentId, saved.getMandateId(), holderWalletId, normTrace, now);
        saveIdempotencySuccessRaw("CREATE_MANDATE:" + callerSubject, idempotencyKey, reqHash, saved.getMandateId(), now);
        return saved;
    }

    @Transactional(readOnly = true)
    public CbdcJourneyMandate getMandate(String mandateId, String callerSubject) {
        CbdcJourneyMandate mandate = mandateRepository.findById(mandateId)
                .orElseThrow(() -> new CbdcJourneyException(404, "mandate_not_found", "Mandate not found: " + mandateId));
        mandate.assertOwnedBy(callerSubject);
        return mandate;
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyMandate revokeMandate(
            String mandateId,
            String callerSubject,
            String reason,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "REVOKE_MANDATE:" + mandateId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of("mandateId", mandateId, "callerSubject", callerSubject, "reason", reason));
        Optional<String> replayId = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return getMandate(replayId.get(), callerSubject);
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<String> postLockReplay = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (postLockReplay.isPresent()) {
            return getMandate(postLockReplay.get(), callerSubject);
        }
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.revoke(reason, now);
            CbdcJourneyMandate saved = mandateRepository.save(mandate);
            recordAudit(CbdcJourneyCode.MANDATE, "REVOKED", reason, saved.getAgentId(), saved.getMandateId(), saved.getHolderWalletId(), normTrace, now);
            saveIdempotencySuccessRaw(scope, idempotencyKey, reqHash, saved.getMandateId(), now);
            return saved;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.MANDATE, "DENIED", denied.getMessage(), callerSubject, mandate.getMandateId(), mandate.getHolderWalletId(), normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcHitlApproval resolveHitl(String challengeId, String approverId, boolean approve, String note, String idempotencyKey, String traceparent) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "RESOLVE_HITL:" + challengeId + ":" + approverId;
        String reqHash = canonicalHash(Map.of("challengeId", challengeId, "approverId", approverId, "approve", String.valueOf(approve)));
        Optional<String> replayId = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return hitlRepository.findByIdForUpdate(replayId.get())
                    .orElseThrow(() -> new CbdcJourneyException(404, "hitl_not_found", "HITL challenge not found: " + challengeId));
        }
        CbdcHitlApproval challenge = hitlRepository.findByIdForUpdate(challengeId)
                .orElseThrow(() -> new CbdcJourneyException(404, "hitl_not_found", "HITL challenge not found: " + challengeId));
        CbdcJourneyMandate mandate = requireMandateForUpdate(challenge.getMandateId());
        try {
            if (approverId == null || approverId.isBlank() || approverId.trim().equalsIgnoreCase(mandate.getAgentId())) {
                throw new CbdcJourneyDeniedException(403, "dual_control_violation",
                        "Dual-control HITL approver must differ from mandate owner");
            }
            challenge.resolve(approverId, approve, note, now);
            CbdcHitlApproval saved = hitlRepository.save(challenge);
            recordAudit(CbdcJourneyCode.HITL, approve ? "APPROVED" : "DENIED",
                    "HITL resolved by " + approverId, challenge.getInitiatorAgentId(), challenge.getMandateId(), mandate.getHolderWalletId(), normTrace, now);
            saveIdempotencySuccessRaw(scope, idempotencyKey, reqHash, saved.getChallengeId(), now);
            return saved;
        } catch (CbdcJourneyDeniedException denied) {
            hitlRepository.save(challenge);
            recordAudit(CbdcJourneyCode.HITL, "DENIED", denied.getMessage(), approverId, challenge.getMandateId(), mandate.getHolderWalletId(), normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyExecutionResult executeCbJ1OnboardingFunding(
            String callerSubject,
            String mandateId,
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger initialFundMinor,
            String idempotencyKey,
            String traceparent
    ) {
        return executeCbJ1OnboardingFunding(
                callerSubject, mandateId, walletId, lfiCode, linkedDepositAccountId,
                tier, currency, initialFundMinor, null, idempotencyKey, traceparent
        );
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcKycRecord upsertKycRecord(
            String verifierSubject,
            String holderSubject,
            CbdcKycRecord.Status status,
            String verificationRef,
            String idempotencyKey,
            String traceparent
    ) {
        if (holderSubject == null || holderSubject.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "holderSubject is required");
        }
        String normalizedHolder = holderSubject.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "UPSERT_KYC:" + normalizedHolder + ":" + verifierSubject;
        String reqHash = canonicalHash(Map.of(
                "holderSubject", normalizedHolder,
                "status", status.name(),
                "verificationRef", verificationRef.trim()
        ));
        Optional<String> replayId = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return getKycRecord(replayId.get());
        }
        CbdcKycRecord record = kycRecordRepository.findBySubject(normalizedHolder)
                .map(existing -> {
                    existing.updateVerification(status, verifierSubject, verificationRef, now);
                    return existing;
                })
                .orElseGet(() -> new CbdcKycRecord(normalizedHolder, status, verifierSubject, verificationRef, now, null));
        CbdcKycRecord saved = kycRecordRepository.save(record);
        recordAudit(CbdcJourneyCode.CB_J1, "KYC_" + status.name(),
                "Trusted KYC record updated by " + verifierSubject + " ref=" + saved.getVerificationRef(),
                verifierSubject, normalizedHolder, normalizedHolder, normTrace, now);
        saveIdempotencySuccessRaw(scope, idempotencyKey, reqHash, saved.getSubject(), now);
        return saved;
    }

    @Transactional(readOnly = true)
    public CbdcKycRecord getKycRecord(String holderSubject) {
        return kycRecordRepository.findBySubject(holderSubject)
                .orElseThrow(() -> new CbdcJourneyException(404, "kyc_record_not_found",
                        "Trusted KYC record not found for subject: " + holderSubject));
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyExecutionResult executeCbJ1OnboardingFunding(
            String callerSubject,
            String mandateId,
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger initialFundMinor,
            String verifiedJwtKycStatus,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normCurr = currency.toUpperCase();
        String effectiveKyc = resolveTrustedKycStatus(callerSubject, verifiedJwtKycStatus);
        String scope = "CB_J1:" + mandateId + ":" + callerSubject;
        Map<String, Object> hashMap = new LinkedHashMap<>();
        hashMap.put("mandateId", mandateId);
        hashMap.put("walletId", walletId);
        hashMap.put("lfiCode", lfiCode);
        hashMap.put("linkedDepositAccountId", linkedDepositAccountId);
        hashMap.put("tier", tier.name());
        hashMap.put("currency", normCurr);
        hashMap.put("initialFundMinor", initialFundMinor.toString());
        hashMap.put("kycStatus", effectiveKyc);
        String reqHash = canonicalHash(hashMap);
        Optional<CbdcJourneyExecutionResult> replay = checkIdempotency(scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<CbdcJourneyExecutionResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.assertWalletMatches(walletId);
            mandate.assertCurrencyMatches(normCurr);
            mandate.assertUsable(CbdcJourneyCode.CB_J1, lfiCode, "DOMESTIC", null, now);
            if (!"PASSED".equals(effectiveKyc)) {
                throw new CbdcJourneyDeniedException(403, "kyc_verification_failed",
                        "KYC verification failed or missing trusted KYC record (status=" + effectiveKyc + "); wallet opening refused for " + walletId);
            }
            var tierLimit = tierLimitsProperties.limitFor(tier);
            CbdcLedgerWallet wallet = walletRepository.findByIdForUpdate(walletId)
                    .orElseGet(() -> CbdcLedgerWallet.openOwnedAtLfi(
                            CbdcWalletOwner.of(mandate.getAgentId()), walletId, lfiCode, linkedDepositAccountId, tier,
                            normCurr, tierLimit.getOfflineCapMinor()));
            wallet.assertCurrency(normCurr);
            BigInteger sweptMinor = wallet.fundWithReverseWaterfall(initialFundMinor, tierLimit.getMaxHoldingMinor());
            walletRepository.save(wallet);

            String execId = "exec-j1-" + UUID.randomUUID().toString().substring(0, 10);
            String auditId = recordAudit(CbdcJourneyCode.CB_J1, "APPROVED",
                    "Wallet provisioned and funded (swept=" + sweptMinor + ")",
                    mandate.getAgentId(), mandateId, walletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J1");
            payload.put("walletId", walletId);
            payload.put("tier", tier.name());
            payload.put("fundedMinor", initialFundMinor.toString());
            payload.put("balanceMinor", wallet.getBalanceMinor().toString());
            payload.put("reverseWaterfallSweptMinor", sweptMinor.toString());
            payload.put("currency", wallet.getCurrency());
            payload.put("mandateId", mandateId);
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.wallet.funded.v1", "com.amanahfi.cbdc.wallet.funded.v1", mandateId, normTrace, now, payload);

            CbdcJourneyExecutionResult result = new CbdcJourneyExecutionResult(
                    execId, CbdcJourneyCode.CB_J1, "COMPLETED", walletId, mandateId,
                    wallet.getBalanceMinor(), sweptMinor, BigInteger.ZERO, wallet.getCurrency(),
                    null, auditId, normTrace, false, now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J1, "DENIED", denied.getMessage(), mandate.getAgentId(), mandateId, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcDepositAccount registerDepositAccount(
            String depositAccountId,
            String lfiCode,
            String currency,
            BigInteger initialBalanceMinor,
            String idempotencyKey,
            String callerSubject
    ) {
        Instant now = Instant.now(clock);
        String normCurr = currency.toUpperCase();
        String scope = "REGISTER_DEPOSIT:" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "depositAccountId", depositAccountId,
                "lfiCode", lfiCode,
                "currency", normCurr,
                "initialBalanceMinor", initialBalanceMinor.toString()
        ));
        Optional<String> replayId = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return getDepositAccount(replayId.get());
        }
        if (depositAccountRepository.findById(depositAccountId).isPresent()) {
            throw new CbdcJourneyException(409, "deposit_already_exists",
                    "Deposit account already exists: " + depositAccountId);
        }
        CbdcDepositAccount created = depositAccountRepository.save(
                CbdcDepositAccount.open(depositAccountId, lfiCode, normCurr, initialBalanceMinor)
        );
        saveIdempotencySuccessRaw(scope, idempotencyKey, reqHash, created.getDepositAccountId(), now);
        return created;
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcWalletFundingResult fundWalletFromDeposit(
            String callerSubject,
            String mandateId,
            String walletId,
            String depositAccountId,
            BigInteger amountMinor,
            String currency,
            String idempotencyKey,
            String traceparent
    ) {
        fundRateLimiter.checkAndConsume(callerSubject, walletId);
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normCurr = currency.toUpperCase();
        String scope = "CB_J2_FUND:" + mandateId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "mandateId", mandateId,
                "walletId", walletId,
                "depositAccountId", depositAccountId,
                "amountMinor", amountMinor.toString(),
                "currency", normCurr
        ));
        Optional<CbdcWalletFundingResult> replay = checkIdempotency(scope, idempotencyKey, reqHash, now, CbdcWalletFundingResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<CbdcWalletFundingResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcWalletFundingResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        CbdcLedgerWallet wallet = requireWalletForUpdate(walletId);
        CbdcDepositAccount deposit = depositAccountRepository.findByIdForUpdate(depositAccountId)
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                        "Deposit account not found: " + depositAccountId));
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.assertWalletMatches(walletId);
            mandate.assertCurrencyMatches(normCurr);
            mandate.assertUsable(CbdcJourneyCode.CB_J2_FUND, wallet.getLfiCode(), "DOMESTIC", null, now);
            wallet.assertActive();
            wallet.assertCurrency(normCurr);
            if (!wallet.hasLinkedDepositAccount()) {
                throw new CbdcJourneyDeniedException(422, "no_linked_deposit_account",
                        "Wallet " + walletId + " has no linked deposit account");
            }
            if (!depositAccountId.equals(wallet.getLinkedDepositAccountId())) {
                throw new CbdcJourneyDeniedException(422, "deposit_account_mismatch",
                        "Deposit account " + depositAccountId + " is not linked to wallet " + walletId);
            }
            deposit.assertCurrency(normCurr);
            BigInteger configuredMaxHolding = tierLimitsProperties.limitFor(wallet.getTier()).getMaxHoldingMinor();
            wallet.creditStrictWithinHoldingLimit(amountMinor, configuredMaxHolding);
            deposit.debit(amountMinor);

            depositAccountRepository.save(deposit);
            walletRepository.save(wallet);

            String execId = "exec-j2f-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-dep-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.DEPOSIT_DEBIT,
                    walletId,
                    depositAccountId,
                    amountMinor,
                    normCurr,
                    deposit.getBalanceMinor(),
                    normTrace,
                    now
            ));
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-wal-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.CBDC_WALLET_CREDIT,
                    walletId,
                    depositAccountId,
                    amountMinor,
                    normCurr,
                    wallet.getBalanceMinor(),
                    normTrace,
                    now
            ));

            String auditId = recordAudit(CbdcJourneyCode.CB_J2_FUND, "APPROVED",
                    "Funded wallet 1:1 from deposit " + depositAccountId + " amount=" + amountMinor,
                    mandate.getAgentId(), mandateId, walletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J2-FUND");
            payload.put("executionId", execId);
            payload.put("walletId", walletId);
            payload.put("depositAccountId", depositAccountId);
            payload.put("fundedMinor", amountMinor.toString());
            payload.put("walletBalanceAfterMinor", wallet.getBalanceMinor().toString());
            payload.put("depositBalanceAfterMinor", deposit.getBalanceMinor().toString());
            payload.put("currency", normCurr);
            payload.put("mandateId", mandateId);
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.wallet.funding.settled.v1", "com.amanahfi.cbdc.wallet.funding.settled.v1", mandateId, normTrace, now, payload);

            CbdcWalletFundingResult result = new CbdcWalletFundingResult(
                    execId,
                    CbdcJourneyCode.CB_J2_FUND,
                    "COMPLETED",
                    walletId,
                    depositAccountId,
                    mandateId,
                    amountMinor,
                    amountMinor,
                    wallet.getBalanceMinor(),
                    deposit.getBalanceMinor(),
                    normCurr,
                    auditId,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J2_FUND, "DENIED", denied.getMessage(), mandate.getAgentId(), mandateId, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcLedgerWallet openWallet(
            String callerSubject,
            String mandateId,
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            String verifiedJwtKycStatus,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normCurr = currency.toUpperCase();
        String normDeposit = (linkedDepositAccountId == null || linkedDepositAccountId.isBlank())
                ? null : linkedDepositAccountId.trim();
        String effectiveKyc = resolveTrustedKycStatus(callerSubject, verifiedJwtKycStatus);
        String scope = "OPEN_WALLET:" + mandateId + ":" + callerSubject;
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("mandateId", mandateId);
        canonical.put("walletId", walletId);
        canonical.put("lfiCode", lfiCode);
        canonical.put("linkedDepositAccountId", normDeposit == null ? "" : normDeposit);
        canonical.put("tier", tier.name());
        canonical.put("currency", normCurr);
        canonical.put("kycStatus", effectiveKyc);
        String reqHash = canonicalHash(canonical);
        Optional<String> replayId = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return getWallet(replayId.get());
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<String> postLockReplay = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (postLockReplay.isPresent()) {
            return getWallet(postLockReplay.get());
        }
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.assertWalletMatches(walletId);
            mandate.assertCurrencyMatches(normCurr);
            mandate.assertActiveStatus(now);
            if (!"PASSED".equals(effectiveKyc)) {
                throw new CbdcJourneyDeniedException(403, "kyc_verification_failed",
                        "KYC verification failed or missing trusted KYC record (status=" + effectiveKyc
                                + "); wallet opening refused for " + walletId);
            }
            if (walletRepository.findById(walletId).isPresent()) {
                throw new CbdcJourneyException(409, "wallet_already_exists",
                        "Digital Dirham wallet already exists: " + walletId);
            }
            if (normDeposit != null) {
                depositAccountRepository.findById(normDeposit)
                        .ifPresent(dep -> dep.assertCurrency(normCurr));
            }
            var tierLimit = tierLimitsProperties.limitFor(tier);
            CbdcLedgerWallet saved = walletRepository.save(CbdcLedgerWallet.openOwnedAtLfi(
                    CbdcWalletOwner.of(callerSubject), walletId, lfiCode, normDeposit, tier, normCurr,
                    tierLimit.getOfflineCapMinor()));
            recordAudit(CbdcJourneyCode.CB_J1, "APPROVED",
                    "Wallet opened (depositLinked=" + saved.hasLinkedDepositAccount() + ")",
                    callerSubject, mandateId, walletId, normTrace, now);
            saveIdempotencySuccessRaw(scope, idempotencyKey, reqHash, saved.getWalletId(), now);
            return saved;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J1, "DENIED", denied.getMessage(), callerSubject, mandateId, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    public CbdcIncomingTransferResult receiveIncomingTransferWithSweep(
            String callerSubject,
            String walletId,
            String transferId,
            BigInteger amountMinor,
            String currency,
            String senderRef,
            String idempotencyKey,
            String traceparent
    ) {
        fundRateLimiter.checkAndConsume(callerSubject, walletId);
        if (transferId == null || transferId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "transferId is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "currency is required");
        }
        if (amountMinor == null) {
            throw new CbdcJourneyException(400, "invalid_request", "amountMinor is required");
        }
        String normTransferId = transferId.trim();
        String normSender = (senderRef == null || senderRef.isBlank()) ? "EXTERNAL-TRANSFER" : senderRef.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normCurr = currency.trim().toUpperCase();
        String scope = "INCOMING_TRANSFER:" + walletId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "walletId", walletId,
                "transferId", normTransferId,
                "amountMinor", amountMinor.toString(),
                "currency", normCurr,
                "senderRef", normSender
        ));
        try {
            return executeInTx(() -> executeIncomingTransferWithSweepTx(
                    callerSubject, walletId, normTransferId, amountMinor, normCurr, normSender,
                    idempotencyKey, scope, reqHash, normTrace, now));
        } catch (DataIntegrityViolationException ex) {
            return recoverIncomingTransferConflict(scope, idempotencyKey, normTransferId, reqHash, now);
        }
    }

    private CbdcIncomingTransferResult executeIncomingTransferWithSweepTx(
            String callerSubject,
            String walletId,
            String normTransferId,
            BigInteger amountMinor,
            String normCurr,
            String normSender,
            String idempotencyKey,
            String scope,
            String reqHash,
            String normTrace,
            Instant now
    ) {
        Optional<CbdcIncomingTransferResult> replay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcIncomingTransferResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        Optional<CbdcIncomingTransferResult> transferReplay = checkIncomingTransferReplay(normTransferId, reqHash);
        if (transferReplay.isPresent()) {
            return transferReplay.get();
        }

        CbdcLedgerWallet wallet = requireWalletForUpdate(walletId);
        CbdcDepositAccount linkedDeposit = wallet.hasLinkedDepositAccount()
                ? depositAccountRepository.findByIdForUpdate(wallet.getLinkedDepositAccountId())
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                        "Linked deposit account not found: " + wallet.getLinkedDepositAccountId()))
                : null;

        Optional<CbdcIncomingTransferResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcIncomingTransferResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        Optional<CbdcIncomingTransferResult> postLockTransferReplay = checkIncomingTransferReplay(normTransferId, reqHash);
        if (postLockTransferReplay.isPresent()) {
            return postLockTransferReplay.get();
        }

        try {
            wallet.assertCurrency(normCurr);
            if (linkedDeposit != null) {
                linkedDeposit.assertCurrency(normCurr);
            }
            BigInteger walletBefore = wallet.getBalanceMinor();
            BigInteger maxHolding = tierLimitsProperties.limitFor(wallet.getTier()).getMaxHoldingMinor();
            BigInteger sweptMinor = wallet.receiveIncomingWithSweep(amountMinor, maxHolding);
            BigInteger creditedWalletMinor = amountMinor.subtract(sweptMinor);

            walletRepository.save(wallet);
            String execId = "exec-j3s-" + UUID.randomUUID().toString().substring(0, 10);

            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-inc-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.INCOMING_TRANSFER_CREDIT,
                    walletId,
                    wallet.getLinkedDepositAccountId(),
                    amountMinor,
                    normCurr,
                    walletBefore.add(amountMinor),
                    normTrace,
                    now,
                    normTransferId
            ));

            BigInteger depositBalanceAfter = linkedDeposit != null ? linkedDeposit.getBalanceMinor() : null;
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositAccountRepository.save(linkedDeposit);
                depositBalanceAfter = linkedDeposit.getBalanceMinor();

                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swd-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_WALLET_DEBIT,
                        walletId,
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        normCurr,
                        wallet.getBalanceMinor(),
                        normTrace,
                        now,
                        normTransferId
                ));
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        walletId,
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        normCurr,
                        depositBalanceAfter,
                        normTrace,
                        now,
                        normTransferId
                ));
            }

            String auditId = recordAudit(
                    CbdcJourneyCode.CB_J3_SWEEP,
                    "APPROVED",
                    "Incoming transfer " + normTransferId + " settled (received=" + amountMinor + ", swept=" + sweptMinor + ")",
                    callerSubject,
                    walletId,
                    walletId,
                    normTrace,
                    now
            );

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J3-SWEEP");
            payload.put("executionId", execId);
            payload.put("transferId", normTransferId);
            payload.put("walletId", walletId);
            payload.put("linkedDepositAccountId", wallet.getLinkedDepositAccountId());
            payload.put("receivedMinor", amountMinor.toString());
            payload.put("creditedWalletMinor", creditedWalletMinor.toString());
            payload.put("sweptToDepositMinor", sweptMinor.toString());
            payload.put("walletBalanceAfterMinor", wallet.getBalanceMinor().toString());
            payload.put("depositBalanceAfterMinor", depositBalanceAfter == null ? null : depositBalanceAfter.toString());
            payload.put("currency", normCurr);
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.transfer.swept.v1", "com.amanahfi.cbdc.transfer.swept.v1", walletId, normTrace, now, payload);

            CbdcIncomingTransferResult result = new CbdcIncomingTransferResult(
                    execId,
                    normTransferId,
                    walletId,
                    wallet.getLinkedDepositAccountId(),
                    "COMPLETED",
                    amountMinor,
                    creditedWalletMinor,
                    sweptMinor,
                    wallet.getBalanceMinor(),
                    depositBalanceAfter,
                    normCurr,
                    auditId,
                    normTrace,
                    false,
                    now
            );
            incomingTransferRepository.save(new CbdcIncomingTransfer(
                    normTransferId,
                    execId,
                    walletId,
                    normSender,
                    amountMinor,
                    creditedWalletMinor,
                    sweptMinor,
                    normCurr,
                    "COMPLETED",
                    auditId,
                    normTrace,
                    reqHash,
                    toJson(result),
                    now
            ));
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J3_SWEEP, "DENIED", denied.getMessage(), callerSubject, walletId, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    private <T> T executeInTx(Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        AtomicReference<CbdcJourneyDeniedException> deniedRef = new AtomicReference<>();
        T result = transactionTemplate.execute(status -> {
            try {
                return action.get();
            } catch (CbdcJourneyDeniedException denied) {
                deniedRef.set(denied);
                return null;
            }
        });
        if (deniedRef.get() != null) {
            throw deniedRef.get();
        }
        return result;
    }

    public CbdcP2pTransferResult executeP2pTransfer(
            String callerSubject,
            String sourceWalletId,
            String targetWalletId,
            BigInteger amountMinor,
            String currency,
            String transferId,
            String idempotencyKey,
            String traceparent
    ) {
        fundRateLimiter.checkAndConsume(callerSubject, sourceWalletId);
        if (sourceWalletId == null || sourceWalletId.isBlank() || targetWalletId == null || targetWalletId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "sourceWalletId and targetWalletId are required");
        }
        if (currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "currency is required");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "P2P transfer amountMinor must be positive");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normSource = sourceWalletId.trim();
        String normTarget = targetWalletId.trim();
        if (normSource.equals(normTarget)) {
            throw new CbdcJourneyDeniedException(422, "self_transfer_not_allowed",
                    "Source and target wallet cannot be the same: " + normSource);
        }
        String normIdem = idempotencyKey.trim();
        String normTransferId = CbdcTransferIdPolicy.normalize(
                (transferId == null || transferId.isBlank()) ? normIdem : transferId);
        String normCurr = currency.trim().toUpperCase();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_J4_P2P:" + normSource + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "sourceWalletId", normSource,
                "targetWalletId", normTarget,
                "transferId", normTransferId,
                "amountMinor", amountMinor.toString(),
                "currency", normCurr
        ));
        try {
            return executeInTx(() -> executeP2pTransferTx(
                    callerSubject, normSource, normTarget, normTransferId, amountMinor, normCurr,
                    normIdem, scope, reqHash, normTrace, now));
        } catch (DataIntegrityViolationException ex) {
            return recoverP2pTransferConflict(scope, normIdem, normSource, normTransferId, reqHash, now);
        }
    }

    private CbdcP2pTransferResult executeP2pTransferTx(
            String callerSubject,
            String normSource,
            String normTarget,
            String normTransferId,
            BigInteger amountMinor,
            String normCurr,
            String normIdem,
            String scope,
            String reqHash,
            String normTrace,
            Instant now
    ) {
        Optional<CbdcP2pTransferResult> idemReplay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcP2pTransferResult.class);
        if (idemReplay.isPresent()) {
            return idemReplay.get().asReplay();
        }
        Optional<CbdcP2pTransferResult> xferReplay = checkP2pTransferReplay(normSource, normIdem, normTransferId, reqHash);
        if (xferReplay.isPresent()) {
            return xferReplay.get();
        }

        // Lexicographical lock ordering across distinct wallets eliminates P2P AB-BA deadlocks.
        String firstId = normSource.compareTo(normTarget) < 0 ? normSource : normTarget;
        String secondId = normSource.compareTo(normTarget) < 0 ? normTarget : normSource;
        CbdcLedgerWallet firstWallet = requireWalletForUpdate(firstId);
        CbdcLedgerWallet secondWallet = requireWalletForUpdate(secondId);
        CbdcLedgerWallet sourceWallet = firstId.equals(normSource) ? firstWallet : secondWallet;
        CbdcLedgerWallet targetWallet = firstId.equals(normSource) ? secondWallet : firstWallet;
        CbdcDepositAccount linkedDeposit = targetWallet.hasLinkedDepositAccount()
                ? depositAccountRepository.findByIdForUpdate(targetWallet.getLinkedDepositAccountId())
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                        "Linked deposit account not found: " + targetWallet.getLinkedDepositAccountId()))
                : null;

        Optional<CbdcP2pTransferResult> postLockIdem = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcP2pTransferResult.class);
        if (postLockIdem.isPresent()) {
            return postLockIdem.get().asReplay();
        }
        Optional<CbdcP2pTransferResult> postLockXfer = checkP2pTransferReplay(normSource, normIdem, normTransferId, reqHash);
        if (postLockXfer.isPresent()) {
            return postLockXfer.get();
        }

        try {
            sourceWallet.assertOwnedBy(callerSubject);
            sourceWallet.assertActiveForP2p("source");
            targetWallet.assertActiveForP2p("target");
            sourceWallet.assertCurrency(normCurr);
            targetWallet.assertCurrency(normCurr);

            var sourceLimits = tierLimitsProperties.limitFor(sourceWallet.getTier());
            sourceWallet.debitForTransfer(
                    amountMinor, true, sourceLimits.getPerTxCapMinor(), sourceLimits.getDailyCapMinor(),
                    LocalDate.ofInstant(now, ZoneOffset.UTC));

            BigInteger targetMaxHolding = tierLimitsProperties.limitFor(targetWallet.getTier()).getMaxHoldingMinor();
            BigInteger sweptMinor = targetWallet.receiveIncomingWithSweep(amountMinor, targetMaxHolding);
            BigInteger creditedTargetMinor = amountMinor.subtract(sweptMinor);

            walletRepository.save(sourceWallet);
            walletRepository.save(targetWallet);

            String execId = "exec-j4p-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-p2d-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.P2P_DEBIT,
                    normSource,
                    null,
                    amountMinor,
                    normCurr,
                    sourceWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    normTransferId
            ));
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-p2c-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.P2P_CREDIT,
                    normTarget,
                    null,
                    creditedTargetMinor,
                    normCurr,
                    targetWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    normTransferId
            ));
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositAccountRepository.save(linkedDeposit);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        normTarget,
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        normCurr,
                        linkedDeposit.getBalanceMinor(),
                        normTrace,
                        now,
                        normTransferId
                ));
            }

            String auditId = recordAudit(
                    CbdcJourneyCode.CB_J4_P2P,
                    "APPROVED",
                    "P2P transfer " + normTransferId + " confirmed (" + normSource + " -> " + normTarget + ", amount=" + amountMinor + ")",
                    callerSubject,
                    null,
                    normSource,
                    normTrace,
                    now
            );

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventName", "DigitalDirhamTransactionConfirmedEvent");
            payload.put("journeyCode", "CB-J4-P2P");
            payload.put("executionId", execId);
            payload.put("transferId", normTransferId);
            payload.put("sourceWalletId", normSource);
            payload.put("targetWalletId", normTarget);
            payload.put("amountMinor", amountMinor.toString());
            payload.put("creditedTargetMinor", creditedTargetMinor.toString());
            payload.put("sweptToDepositMinor", sweptMinor.toString());
            payload.put("currency", normCurr);
            payload.put("status", "CONFIRMED");
            payload.put("occurredAt", now.toString());
            String eventId = appendOutbox("cbdc.p2p.confirmed.v1", "com.amanahfi.cbdc.p2p.confirmed.v1",
                    normSource, normTrace, now, payload);

            CbdcP2pTransferResult result = new CbdcP2pTransferResult(
                    execId,
                    normTransferId,
                    normSource,
                    normTarget,
                    amountMinor,
                    creditedTargetMinor,
                    sweptMinor,
                    sourceWallet.getBalanceMinor(),
                    targetWallet.getBalanceMinor(),
                    normCurr,
                    "CONFIRMED",
                    auditId,
                    eventId,
                    normTrace,
                    false,
                    now
            );
            p2pTransferRepository.save(new CbdcP2pTransfer(
                    normTransferId,
                    execId,
                    normSource,
                    normTarget,
                    normIdem,
                    amountMinor,
                    normCurr,
                    "CONFIRMED",
                    eventId,
                    auditId,
                    normTrace,
                    reqHash,
                    toJson(result),
                    now
            ));
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J4_P2P, "DENIED", denied.getMessage(), callerSubject, null, normSource, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    private CbdcP2pTransferResult recoverP2pTransferConflict(
            String scope,
            String normIdem,
            String normSource,
            String normTransferId,
            String reqHash,
            Instant now
    ) {
        return executeInTx(() -> {
            Optional<CbdcP2pTransferResult> xferReplay = checkP2pTransferReplay(normSource, normIdem, normTransferId, reqHash);
            if (xferReplay.isPresent()) {
                return xferReplay.get();
            }
            Optional<CbdcP2pTransferResult> idemReplay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcP2pTransferResult.class);
            if (idemReplay.isPresent()) {
                return idemReplay.get().asReplay();
            }
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Concurrent P2P transfer or idempotency conflict for transferId: " + normTransferId);
        });
    }

    private Optional<CbdcP2pTransferResult> checkP2pTransferReplay(
            String senderWalletId,
            String idempotencyKey,
            String transferId,
            String reqHash
    ) {
        Optional<CbdcP2pTransfer> byId = p2pTransferRepository.findByTransferId(transferId);
        if (byId.isPresent()) {
            CbdcP2pTransfer rec = byId.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "transferId already processed with different request payload: " + transferId);
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcP2pTransferResult.class).asReplay());
        }
        Optional<CbdcP2pTransfer> bySenderIdem = p2pTransferRepository.findBySenderWalletIdAndIdempotencyKey(senderWalletId, idempotencyKey);
        if (bySenderIdem.isPresent()) {
            CbdcP2pTransfer rec = bySenderIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different request payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcP2pTransferResult.class).asReplay());
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public CbdcP2pTransfer getP2pTransfer(String transferId) {
        return p2pTransferRepository.findByTransferId(transferId)
                .orElseThrow(() -> new CbdcJourneyException(404, "transfer_not_found",
                        "P2P transfer not found: " + transferId));
    }

    /**
     * Status read scoped to the parties of the transfer: the owner of the source or target wallet,
     * or a caller holding the operator role. Reports the stored settlement result (credited and
     * swept amounts), not just the requested amount.
     */
    @Transactional(readOnly = true)
    public CbdcP2pTransferResult getP2pTransferResultFor(String callerSubject, boolean operator, String transferId) {
        CbdcP2pTransfer transfer = getP2pTransfer(transferId);
        if (!operator) {
            boolean party = walletRepository.findById(transfer.senderWalletId()).map(w -> w.isOwnedBy(callerSubject)).orElse(false)
                    || walletRepository.findById(transfer.recipientWalletId()).map(w -> w.isOwnedBy(callerSubject)).orElse(false);
            if (!party) {
                throw new CbdcJourneyException(403, "transfer_access_denied",
                        "Authenticated caller is not a party to this transfer");
            }
        }
        return fromJson(transfer.responseJson(), CbdcP2pTransferResult.class);
    }

    @Transactional(readOnly = true)
    public List<CbdcOutboxEvent> listOutboxEvents(String topic, String ceType, String transferId) {
        return outboxRepository.findAll().stream()
                .filter(e -> topic == null || topic.isBlank() || topic.equals(e.topic()))
                .filter(e -> ceType == null || ceType.isBlank() || ceType.equals(e.ceType()))
                .filter(e -> {
                    if (transferId == null || transferId.isBlank()) {
                        return true;
                    }
                    try {
                        var tree = objectMapper.readTree(e.payloadJson());
                        return transferId.equals(tree.path("transferId").asText(""));
                    } catch (JsonProcessingException ex) {
                        return false;
                    }
                })
                .toList();
    }

    private CbdcIncomingTransferResult recoverIncomingTransferConflict(
            String scope,
            String idempotencyKey,
            String normTransferId,
            String reqHash,
            Instant now
    ) {
        return executeInTx(() -> {
            Optional<CbdcIncomingTransferResult> transferReplay = checkIncomingTransferReplay(normTransferId, reqHash);
            if (transferReplay.isPresent()) {
                return transferReplay.get();
            }
            Optional<CbdcIncomingTransferResult> idemReplay = checkIdempotency(
                    scope, idempotencyKey, reqHash, now, CbdcIncomingTransferResult.class);
            if (idemReplay.isPresent()) {
                return idemReplay.get().asReplay();
            }
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Concurrent transfer or idempotency conflict for transferId: " + normTransferId);
        });
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcFreezeDecisionResult applyFreezeDecision(
            String officerSubject,
            String walletId,
            String decision,
            String reason,
            String idempotencyKey,
            String traceparent
    ) {
        if (decision == null || (!"FREEZE".equalsIgnoreCase(decision.trim()) && !"UNFREEZE".equalsIgnoreCase(decision.trim()))) {
            throw new CbdcJourneyException(400, "invalid_request", "decision must be FREEZE or UNFREEZE");
        }
        if (reason == null || reason.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "reason is required");
        }
        String normDecision = decision.trim().toUpperCase();
        String normReason = reason.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "FREEZE_DECISION:" + walletId + ":" + officerSubject;
        String reqHash = canonicalHash(Map.of(
                "walletId", walletId,
                "decision", normDecision,
                "reason", normReason
        ));
        Optional<CbdcFreezeDecisionResult> replay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcFreezeDecisionResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcLedgerWallet wallet = requireWalletForUpdate(walletId);
        Optional<CbdcFreezeDecisionResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcFreezeDecisionResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        try {
            if ("FREEZE".equals(normDecision)) {
                wallet.freeze(normReason);
            } else {
                wallet.unfreeze(normReason);
            }
            walletRepository.save(wallet);
            String auditId = recordAudit(
                    CbdcJourneyCode.COMPLIANCE,
                    normDecision,
                    normReason,
                    officerSubject,
                    null,
                    walletId,
                    normTrace,
                    now
            );
            Map<String, Object> auditEvent = new LinkedHashMap<>();
            auditEvent.put("auditId", auditId);
            auditEvent.put("walletId", walletId);
            auditEvent.put("decision", normDecision);
            auditEvent.put("reason", normReason);
            auditEvent.put("actorId", officerSubject);
            auditEvent.put("occurredAt", now.toString());
            appendOutbox("cbdc.wallet.freeze.audited.v1", "com.amanahfi.cbdc.wallet.freeze.audited.v1",
                    walletId, normTrace, now, auditEvent);

            CbdcFreezeDecisionResult result = new CbdcFreezeDecisionResult(
                    auditId,
                    walletId,
                    normDecision,
                    normReason,
                    wallet.isFrozen(),
                    officerSubject,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.COMPLIANCE, "DENIED", denied.getMessage(), officerSubject, null, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyExecutionResult executeCbJ2Pay(
            String callerSubject,
            String mandateId,
            String sourceWalletId,
            String targetId,
            CbdcPaymentRail rail,
            BigInteger amountMinor,
            String currency,
            String hitlChallengeId,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normCurr = currency.toUpperCase();
        String scope = "CB_J2:" + mandateId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "mandateId", mandateId,
                "sourceWalletId", sourceWalletId,
                "targetId", targetId,
                "rail", rail.name(),
                "amountMinor", amountMinor.toString(),
                "currency", normCurr
        ));
        Optional<CbdcJourneyExecutionResult> replay = checkIdempotency(scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<CbdcJourneyExecutionResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.assertWalletMatches(sourceWalletId);
            mandate.assertCurrencyMatches(normCurr);
            mandate.assertUsable(CbdcJourneyCode.CB_J2, targetId, "DOMESTIC", amountMinor, now);
            CbdcLedgerWallet wallet = requireWalletForUpdate(sourceWalletId);
            wallet.assertCurrency(normCurr);
            if (mandate.requiresHitl(amountMinor)) {
                String fp = CbdcHitlApproval.fingerprint(
                        CbdcJourneyCode.CB_J2, mandateId, sourceWalletId, targetId,
                        amountMinor.toString(), normCurr, rail.name());
                if (hitlChallengeId == null || hitlChallengeId.isBlank()) {
                    return issuePendingHitl(scope, idempotencyKey, reqHash, CbdcJourneyCode.CB_J2, mandate, sourceWalletId, fp, normCurr, normTrace, now);
                }
                consumeHitl(hitlChallengeId, mandateId, fp, now);
            }
            var walletLimits = tierLimitsProperties.limitFor(wallet.getTier());
            LocalDate windowDate = LocalDate.ofInstant(now, ZoneOffset.UTC);
            if (rail == CbdcPaymentRail.OFFLINE_SYNC) {
                wallet.syncOfflineSpend(amountMinor, walletLimits.getDailyCapMinor(), windowDate);
            } else {
                wallet.debitForTransfer(
                        amountMinor, true, walletLimits.getPerTxCapMinor(), walletLimits.getDailyCapMinor(),
                        windowDate);
            }
            mandate.consumeDailySpend(amountMinor, now);
            walletRepository.save(wallet);
            mandateRepository.save(mandate);

            String execId = "exec-j2-" + UUID.randomUUID().toString().substring(0, 10);
            String auditId = recordAudit(CbdcJourneyCode.CB_J2, "APPROVED",
                    "Settled " + rail.name() + " payment to " + targetId,
                    mandate.getAgentId(), mandateId, sourceWalletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J2");
            payload.put("executionId", execId);
            payload.put("rail", rail.name());
            payload.put("sourceWalletId", sourceWalletId);
            payload.put("targetId", targetId);
            payload.put("amountMinor", amountMinor.toString());
            payload.put("currency", normCurr);
            payload.put("mandateId", mandateId);
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.payment.settled.v1", "com.amanahfi.cbdc.payment.settled.v1", mandateId, normTrace, now, payload);

            CbdcJourneyExecutionResult result = new CbdcJourneyExecutionResult(
                    execId, CbdcJourneyCode.CB_J2, "COMPLETED", sourceWalletId, mandateId,
                    amountMinor, BigInteger.ZERO, amountMinor, normCurr,
                    hitlChallengeId, auditId, normTrace, false, now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J2, "DENIED", denied.getMessage(), callerSubject, mandateId, sourceWalletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyExecutionResult executeCbJ3Disbursement(
            String callerSubject,
            String mandateId,
            String sourceWalletId,
            CbdcDisbursementMode mode,
            List<String> recipientWalletIds,
            BigInteger perRecipientMinor,
            String currency,
            boolean conditionMet,
            String hitlChallengeId,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normCurr = currency.toUpperCase();
        BigInteger totalMinor = perRecipientMinor.multiply(BigInteger.valueOf(recipientWalletIds.size()));
        String targetBatch = String.join(",", recipientWalletIds);
        String scope = "CB_J3:" + mandateId + ":" + callerSubject;
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("mandateId", mandateId);
        canonical.put("sourceWalletId", sourceWalletId);
        canonical.put("mode", mode.name());
        canonical.put("recipients", recipientWalletIds);
        canonical.put("perRecipientMinor", perRecipientMinor.toString());
        canonical.put("totalMinor", totalMinor.toString());
        canonical.put("currency", normCurr);
        canonical.put("conditionMet", String.valueOf(conditionMet));
        String reqHash = canonicalHash(canonical);
        Optional<CbdcJourneyExecutionResult> replay = checkIdempotency(scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<CbdcJourneyExecutionResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.assertWalletMatches(sourceWalletId);
            mandate.assertCurrencyMatches(normCurr);
            mandate.assertUsable(CbdcJourneyCode.CB_J3, null, "DOMESTIC", totalMinor, now);
            for (String recipientId : recipientWalletIds) {
                if (sourceWalletId.equals(recipientId)) {
                    throw new CbdcJourneyDeniedException(422, "self_disbursement_not_allowed",
                            "Disbursement recipient cannot equal sourceWalletId");
                }
                mandate.assertCounterpartyAllowed(recipientId);
            }
            CbdcLedgerWallet wallet = requireWalletForUpdate(sourceWalletId);
            wallet.assertActive();
            wallet.assertCurrency(normCurr);
            if (mode == CbdcDisbursementMode.ESCROW_RELEASE && !conditionMet) {
                throw new CbdcJourneyDeniedException(422, "escrow_condition_not_met",
                        "Programmable escrow release oracle condition is not satisfied");
            }
            String fp = CbdcHitlApproval.fingerprint(
                    CbdcJourneyCode.CB_J3, mandateId, sourceWalletId,
                    mode.name() + ":" + targetBatch, totalMinor.toString(), normCurr,
                    "per=" + perRecipientMinor);
            if (hitlChallengeId == null || hitlChallengeId.isBlank()) {
                return issuePendingHitl(scope, idempotencyKey, reqHash, CbdcJourneyCode.CB_J3, mandate, sourceWalletId, fp, normCurr, normTrace, now);
            }
            consumeHitl(hitlChallengeId, mandateId, fp, now);

            wallet.debitForTransfer(totalMinor, false);
            mandate.consumeDailySpend(totalMinor, now);
            walletRepository.save(wallet);
            mandateRepository.save(mandate);

            String execId = "exec-j3-" + UUID.randomUUID().toString().substring(0, 10);
            String auditId = recordAudit(CbdcJourneyCode.CB_J3, "APPROVED",
                    "Settled " + mode.name() + " to " + recipientWalletIds.size() + " recipients",
                    mandate.getAgentId(), mandateId, sourceWalletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J3");
            payload.put("executionId", execId);
            payload.put("mode", mode.name());
            payload.put("sourceWalletId", sourceWalletId);
            payload.put("totalAmountMinor", totalMinor.toString());
            payload.put("recipientCount", recipientWalletIds.size());
            payload.put("currency", normCurr);
            payload.put("hitlChallengeId", hitlChallengeId);
            payload.put("mandateId", mandateId);
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.disbursement.settled.v1", "com.amanahfi.cbdc.disbursement.settled.v1", mandateId, normTrace, now, payload);

            CbdcJourneyExecutionResult result = new CbdcJourneyExecutionResult(
                    execId, CbdcJourneyCode.CB_J3, "COMPLETED", sourceWalletId, mandateId,
                    totalMinor, BigInteger.ZERO, totalMinor, normCurr,
                    hitlChallengeId, auditId, normTrace, false, now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J3, "DENIED", denied.getMessage(), callerSubject, mandateId, sourceWalletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcJourneyExecutionResult executeCbJ4CrossBorderPvp(
            String callerSubject,
            String mandateId,
            String sourceWalletId,
            String counterpartyId,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            String corridor,
            String hitlChallengeId,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String srcCurr = sourceCurrency.toUpperCase();
        String tgtCurr = targetCurrency.toUpperCase();
        String scope = "CB_J4:" + mandateId + ":" + callerSubject;
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("mandateId", mandateId);
        canonical.put("sourceWalletId", sourceWalletId);
        canonical.put("counterpartyId", counterpartyId);
        canonical.put("sourceCurrency", srcCurr);
        canonical.put("targetCurrency", tgtCurr);
        canonical.put("sourceAmountMinor", sourceAmountMinor.toString());
        canonical.put("fxRateBps", String.valueOf(fxRateBps));
        canonical.put("corridor", corridor);
        String reqHash = canonicalHash(canonical);
        Optional<CbdcJourneyExecutionResult> replay = checkIdempotency(scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcJourneyMandate mandate = requireMandateForUpdate(mandateId);
        Optional<CbdcJourneyExecutionResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcJourneyExecutionResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        try {
            mandate.assertOwnedBy(callerSubject);
            mandate.assertWalletMatches(sourceWalletId);
            mandate.assertActiveStatus(now);
            CbdcLedgerWallet wallet = requireWalletForUpdate(sourceWalletId);
            wallet.assertActive();

            // Sanctions check -> freeze wallet immediately and commit outbox fact before throwing 422
            if (counterpartyId.toUpperCase().startsWith("SANCTIONED")
                    || counterpartyId.toUpperCase().startsWith("BLOCKED")) {
                wallet.freeze("Sanctions hit on counterparty " + counterpartyId);
                walletRepository.save(wallet);
                Map<String, Object> freezePayload = new LinkedHashMap<>();
                freezePayload.put("journeyCode", "CB-J4");
                freezePayload.put("walletId", sourceWalletId);
                freezePayload.put("counterpartyId", counterpartyId);
                freezePayload.put("reason", wallet.getFreezeReason());
                freezePayload.put("mandateId", mandateId);
                freezePayload.put("occurredAt", now.toString());
                appendOutbox("cbdc.wallet.frozen.v1", "com.amanahfi.cbdc.wallet.frozen.v1", mandateId, normTrace, now, freezePayload);
                recordAudit(CbdcJourneyCode.CB_J4, "FROZEN", wallet.getFreezeReason(),
                        mandate.getAgentId(), mandateId, sourceWalletId, normTrace, now);
                throw new CbdcJourneyDeniedException(422, "sanctions_hit_wallet_frozen",
                        "Sanctions hit detected; Digital Dirham wallet frozen");
            }
            // Digital Dirham "do no harm": cross-border leg must involve AED
            if (!"AED".equals(srcCurr) && !"AED".equals(tgtCurr)) {
                throw new CbdcJourneyDeniedException(422, "do_no_harm_aed_leg_required",
                        "mBridge PvP requires AED domestic leg under Digital Dirham do-no-harm policy");
            }
            mandate.assertCurrencyMatches(srcCurr);
            wallet.assertCurrency(srcCurr);
            mandate.assertUsable(CbdcJourneyCode.CB_J4, counterpartyId, corridor, sourceAmountMinor, now);

            if (mandate.requiresHitl(sourceAmountMinor)) {
                String fp = CbdcHitlApproval.fingerprint(
                        CbdcJourneyCode.CB_J4, mandateId, sourceWalletId,
                        counterpartyId + "@" + corridor, sourceAmountMinor.toString(), srcCurr,
                        "fx=" + fxRateBps);
                if (hitlChallengeId == null || hitlChallengeId.isBlank()) {
                    return issuePendingHitl(scope, idempotencyKey, reqHash, CbdcJourneyCode.CB_J4, mandate, sourceWalletId, fp, srcCurr, normTrace, now);
                }
                consumeHitl(hitlChallengeId, mandateId, fp, now);
            }

            wallet.debitForTransfer(sourceAmountMinor, false);
            mandate.consumeDailySpend(sourceAmountMinor, now);
            walletRepository.save(wallet);
            mandateRepository.save(mandate);

            BigInteger targetAmountMinor = sourceAmountMinor.multiply(BigInteger.valueOf(fxRateBps))
                    .divide(BigInteger.valueOf(10_000L));
            String execId = "exec-j4-" + UUID.randomUUID().toString().substring(0, 10);
            String auditId = recordAudit(CbdcJourneyCode.CB_J4, "APPROVED",
                    "Settled mBridge PvP " + corridor + " to " + counterpartyId,
                    mandate.getAgentId(), mandateId, sourceWalletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J4");
            payload.put("executionId", execId);
            payload.put("sourceWalletId", sourceWalletId);
            payload.put("sourceCurrency", srcCurr);
            payload.put("targetCurrency", tgtCurr);
            payload.put("sourceAmountMinor", sourceAmountMinor.toString());
            payload.put("targetAmountMinor", targetAmountMinor.toString());
            payload.put("corridor", corridor);
            payload.put("mandateId", mandateId);
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.crossborder.pvp.v1", "com.amanahfi.cbdc.crossborder.pvp.v1", mandateId, normTrace, now, payload);

            CbdcJourneyExecutionResult result = new CbdcJourneyExecutionResult(
                    execId, CbdcJourneyCode.CB_J4, "COMPLETED", sourceWalletId, mandateId,
                    sourceAmountMinor, BigInteger.ZERO, targetAmountMinor, tgtCurr,
                    hitlChallengeId, auditId, normTrace, false, now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            if (!"sanctions_hit_wallet_frozen".equals(denied.code())) {
                recordAudit(CbdcJourneyCode.CB_J4, "DENIED", denied.getMessage(), callerSubject, mandateId, sourceWalletId, normTrace, now);
            }
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(readOnly = true)
    public CbdcLedgerWallet getWallet(String walletId) {
        return walletRepository.findById(walletId)
                .orElseThrow(() -> new CbdcJourneyException(404, "wallet_not_found", "Wallet not found: " + walletId));
    }

    @Transactional(readOnly = true)
    public CbdcDepositAccount getDepositAccount(String depositAccountId) {
        return depositAccountRepository.findById(depositAccountId)
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                        "Deposit account not found: " + depositAccountId));
    }

    @Transactional(readOnly = true)
    public List<CbdcLedgerEntry> listWalletLedger(String walletId) {
        getWallet(walletId);
        return ledgerEntryRepository.findByWalletIdOrderByOccurredAtDesc(walletId);
    }

    @Transactional(readOnly = true)
    public List<CbdcLedgerEntry> listSweepLedger(String walletId) {
        getWallet(walletId);
        return ledgerEntryRepository.findByWalletIdAndEntryTypeInOrderByOccurredAtDesc(
                walletId,
                List.of(
                        CbdcLedgerEntry.EntryType.INCOMING_TRANSFER_CREDIT,
                        CbdcLedgerEntry.EntryType.SWEEP_WALLET_DEBIT,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT
                )
        );
    }

    public CbdcTierLimitsProperties getTierLimitsProperties() {
        return tierLimitsProperties;
    }

    @Transactional(readOnly = true)
    public List<CbdcAuditDecision> listAudits() {
        return auditRepository.findAllOrdered();
    }

    private CbdcJourneyExecutionResult issuePendingHitl(
            String scope,
            String idempotencyKey,
            String reqHash,
            CbdcJourneyCode journeyCode,
            CbdcJourneyMandate mandate,
            String walletId,
            String fingerprint,
            String currency,
            String traceparent,
            Instant now
    ) {
        String challengeId = "hitl-" + UUID.randomUUID().toString().substring(0, 12);
        CbdcHitlApproval approval = new CbdcHitlApproval(
                challengeId,
                journeyCode,
                mandate.getMandateId(),
                fingerprint,
                CbdcHitlApproval.Status.PENDING,
                mandate.getAgentId(),
                null,
                null,
                false,
                now.plus(HITL_DEFAULT_TTL),
                null
        );
        hitlRepository.save(approval);
        String auditId = recordAudit(journeyCode, "HITL_REQUIRED",
                "HITL approval challenge issued: " + challengeId,
                mandate.getAgentId(), mandate.getMandateId(), walletId, traceparent, now);
        CbdcJourneyExecutionResult pending = new CbdcJourneyExecutionResult(
                "exec-hitl-" + challengeId,
                journeyCode,
                "HITL_REQUIRED",
                walletId,
                mandate.getMandateId(),
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.ZERO,
                currency,
                challengeId,
                auditId,
                traceparent,
                false,
                now
        );
        saveIdempotencySuccess(scope, idempotencyKey, reqHash, pending, now);
        return pending;
    }

    private void consumeHitl(String challengeId, String mandateId, String fingerprint, Instant now) {
        CbdcHitlApproval approval = hitlRepository.findByIdForUpdate(challengeId)
                .orElseThrow(() -> new CbdcJourneyDeniedException(404, "hitl_not_found", "HITL challenge not found: " + challengeId));
        approval.consumeForExecution(mandateId, fingerprint, now);
        hitlRepository.save(approval);
    }

    private Optional<CbdcIncomingTransferResult> checkIncomingTransferReplay(String transferId, String reqHash) {
        Optional<CbdcIncomingTransfer> existing = incomingTransferRepository.findByTransferId(transferId);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        CbdcIncomingTransfer rec = existing.get();
        if (!rec.requestHash().equals(reqHash)) {
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "transferId already processed with different request payload: " + transferId);
        }
        return Optional.of(fromJson(rec.responseJson(), CbdcIncomingTransferResult.class).asReplay());
    }

    private String resolveTrustedKycStatus(String holderSubject, String verifiedJwtKycStatus) {
        Optional<CbdcKycRecord> trustedRecord = kycRecordRepository.findBySubject(holderSubject);
        if (trustedRecord.isPresent()) {
            return trustedRecord.get().getStatus().name();
        }
        if (verifiedJwtKycStatus != null && !verifiedJwtKycStatus.isBlank()) {
            return verifiedJwtKycStatus.trim().toUpperCase();
        }
        return "MISSING";
    }

    private CbdcJourneyMandate requireMandateForUpdate(String mandateId) {
        return mandateRepository.findByIdForUpdate(mandateId)
                .orElseThrow(() -> new CbdcJourneyException(404, "mandate_not_found", "Mandate not found: " + mandateId));
    }

    private CbdcLedgerWallet requireWalletForUpdate(String walletId) {
        return walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new CbdcJourneyException(404, "wallet_not_found", "Wallet not found: " + walletId));
    }

    private String recordAudit(
            CbdcJourneyCode journeyCode,
            String decision,
            String reason,
            String agentId,
            String mandateId,
            String walletId,
            String traceparent,
            Instant now
    ) {
        String auditId = "aud-" + UUID.randomUUID().toString().substring(0, 12);
        CbdcAuditDecision record = new CbdcAuditDecision(
                auditId, journeyCode, decision, reason, agentId, mandateId, walletId, traceparent, now
        );
        auditRepository.save(record);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("auditId", auditId);
        payload.put("journeyCode", journeyCode.wireCode());
        payload.put("decision", decision);
        payload.put("reason", reason);
        payload.put("agentId", agentId);
        payload.put("mandateId", mandateId == null ? "" : mandateId);
        payload.put("walletId", walletId);
        payload.put("occurredAt", now.toString());
        appendOutbox("cbdc.journey.audit.v1", "com.amanahfi.cbdc.journey.audit.v1",
                mandateId == null ? walletId : mandateId, traceparent, now, payload);
        return auditId;
    }

    private String appendOutbox(
            String topic,
            String ceType,
            String mandateId,
            String traceparent,
            Instant now,
            Map<String, Object> payload
    ) {
        String ceId = "evt-" + UUID.randomUUID().toString().substring(0, 14);
        outboxRepository.save(new CbdcOutboxEvent(
                ceId,
                topic,
                ceType,
                "1.0",
                CE_SOURCE,
                now,
                traceparent,
                mandateId,
                toJson(payload),
                CbdcOutboxEvent.DeliveryStatus.PENDING
        ));
        return ceId;
    }

    private Optional<String> checkIdempotencyId(
            String operation,
            String idempotencyKey,
            String reqHash,
            Instant now
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        Optional<CbdcIdempotencyRecord> existing = idempotencyRepository.find(operation, idempotencyKey.trim());
        if (existing.isEmpty() || !existing.get().expiresAt().isAfter(now)) {
            return Optional.empty();
        }
        CbdcIdempotencyRecord rec = existing.get();
        if (!rec.requestHash().equals(reqHash)) {
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Idempotency-Key already used with different request payload");
        }
        if (rec.denied()) {
            throw new CbdcJourneyDeniedException(rec.httpStatus(), rec.errorCode(), rec.errorDetail());
        }
        return Optional.ofNullable(rec.responseJson());
    }

    private <T> Optional<T> checkIdempotency(
            String operation,
            String idempotencyKey,
            String reqHash,
            Instant now,
            Class<T> type
    ) {
        return checkIdempotencyId(operation, idempotencyKey, reqHash, now).map(raw -> fromJson(raw, type));
    }

    private void saveIdempotencySuccessRaw(String operation, String key, String reqHash, String rawValue, Instant now) {
        idempotencyRepository.save(new CbdcIdempotencyRecord(
                operation, key.trim(), reqHash, false, 200, null, null, rawValue, now, now.plus(IDEMPOTENCY_TTL)
        ));
    }

    private void saveIdempotencySuccess(String operation, String key, String reqHash, Object response, Instant now) {
        saveIdempotencySuccessRaw(operation, key, reqHash, toJson(response), now);
    }

    private void saveIdempotencyDenial(String operation, String key, String reqHash, CbdcJourneyDeniedException denied, Instant now) {
        idempotencyRepository.save(new CbdcIdempotencyRecord(
                operation, key.trim(), reqHash, true, denied.httpStatus(), denied.code(), denied.getMessage(), null, now, now.plus(IDEMPOTENCY_TTL)
        ));
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcWalletTierUpgradeResult upgradeWalletTier(
            String callerSubject,
            String verifiedJwtKycStatus,
            String walletId,
            CbdcWalletTier targetTier,
            String idempotencyKey,
            String traceparent
    ) {
        if (targetTier == null) {
            throw new CbdcJourneyException(400, "invalid_request", "targetTier is required");
        }
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "WALLET_TIER_UPGRADE:" + walletId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "walletId", walletId,
                "targetTier", targetTier.name()
        ));
        Optional<CbdcWalletTierUpgradeResult> replay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcWalletTierUpgradeResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcLedgerWallet wallet = requireWalletForUpdate(walletId);
        Optional<CbdcWalletTierUpgradeResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcWalletTierUpgradeResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        String effectiveKyc = resolveTrustedKycStatus(callerSubject, verifiedJwtKycStatus);
        try {
            wallet.assertOwnedBy(callerSubject);
            if (!"PASSED".equals(effectiveKyc)) {
                throw new CbdcJourneyDeniedException(403, "kyc_verification_failed",
                        "KYC verification failed or missing trusted KYC record (status=" + effectiveKyc
                                + "); tier upgrade refused for " + walletId);
            }
            var targetLimits = tierLimitsProperties.limitFor(targetTier);
            CbdcWalletTier previousTier = wallet.upgradeTier(targetTier, targetLimits.getOfflineCapMinor());
            walletRepository.save(wallet);

            String auditId = recordAudit(CbdcJourneyCode.CB_J1, "APPROVED",
                    "Wallet tier upgraded from " + previousTier.name() + " to " + targetTier.name(),
                    callerSubject, walletId, walletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J1");
            payload.put("walletId", walletId);
            payload.put("previousTier", previousTier.name());
            payload.put("targetTier", targetTier.name());
            payload.put("maxHoldingMinor", targetLimits.getMaxHoldingMinor().toString());
            payload.put("perTxCapMinor", targetLimits.getPerTxCapMinor().toString());
            payload.put("dailyCapMinor", targetLimits.getDailyCapMinor().toString());
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.wallet.tier-upgraded.v1", "com.amanahfi.cbdc.wallet.tier_upgraded.v1",
                    walletId, normTrace, now, payload);

            CbdcWalletTierUpgradeResult result = new CbdcWalletTierUpgradeResult(
                    walletId,
                    previousTier,
                    targetTier,
                    targetLimits.getMaxHoldingMinor(),
                    targetLimits.getPerTxCapMinor(),
                    targetLimits.getDailyCapMinor(),
                    targetLimits.getOfflineCapMinor(),
                    auditId,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J1, "DENIED", denied.getMessage(),
                    callerSubject, walletId, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcWalletSweepResult sweepWalletToLinkedDeposit(
            String callerSubject,
            String walletId,
            BigInteger retainCapMinor,
            String idempotencyKey,
            String traceparent
    ) {
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "WALLET_SWEEP:" + walletId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "walletId", walletId,
                "retainCapMinor", retainCapMinor == null ? "" : retainCapMinor.toString()
        ));
        Optional<CbdcWalletSweepResult> replay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcWalletSweepResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcLedgerWallet wallet = requireWalletForUpdate(walletId);
        CbdcDepositAccount linkedDeposit = wallet.hasLinkedDepositAccount()
                ? depositAccountRepository.findByIdForUpdate(wallet.getLinkedDepositAccountId())
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_account_not_found",
                        "Linked deposit account not found: " + wallet.getLinkedDepositAccountId()))
                : null;
        Optional<CbdcWalletSweepResult> postLockReplay = checkIdempotency(
                scope, idempotencyKey, reqHash, now, CbdcWalletSweepResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        BigInteger effectiveRetain = retainCapMinor != null
                ? retainCapMinor
                : tierLimitsProperties.limitFor(wallet.getTier()).getMaxHoldingMinor();
        try {
            wallet.assertOwnedBy(callerSubject);
            if (linkedDeposit != null) {
                linkedDeposit.assertCurrency(wallet.getCurrency());
            }
            BigInteger sweptMinor = wallet.sweepExcessToLinkedDeposit(effectiveRetain);
            String execId = "exec-swp-" + UUID.randomUUID().toString().substring(0, 10);
            BigInteger depositBalanceAfter = linkedDeposit != null ? linkedDeposit.getBalanceMinor() : BigInteger.ZERO;
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositBalanceAfter = linkedDeposit.getBalanceMinor();
                depositAccountRepository.save(linkedDeposit);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swd-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_WALLET_DEBIT,
                        walletId,
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        wallet.getCurrency(),
                        wallet.getBalanceMinor(),
                        normTrace,
                        now
                ));
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        walletId,
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        wallet.getCurrency(),
                        depositBalanceAfter,
                        normTrace,
                        now
                ));
            }
            walletRepository.save(wallet);
            String auditId = recordAudit(CbdcJourneyCode.CB_J3_SWEEP, "APPROVED",
                    "Explicit reverse-waterfall sweep retainCapMinor=" + effectiveRetain + " sweptMinor=" + sweptMinor,
                    callerSubject, walletId, walletId, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("journeyCode", "CB-J3-SWEEP");
            payload.put("executionId", execId);
            payload.put("transferId", execId);
            payload.put("walletId", walletId);
            payload.put("linkedDepositAccountId", wallet.getLinkedDepositAccountId());
            payload.put("receivedMinor", "0");
            payload.put("creditedWalletMinor", "0");
            payload.put("sweptToDepositMinor", sweptMinor.toString());
            payload.put("walletBalanceAfterMinor", wallet.getBalanceMinor().toString());
            payload.put("depositBalanceAfterMinor", linkedDeposit != null ? depositBalanceAfter.toString() : null);
            payload.put("currency", wallet.getCurrency());
            payload.put("occurredAt", now.toString());
            appendOutbox("cbdc.transfer.swept.v1", "com.amanahfi.cbdc.transfer.swept.v1",
                    walletId, normTrace, now, payload);

            CbdcWalletSweepResult result = new CbdcWalletSweepResult(
                    execId,
                    walletId,
                    wallet.getLinkedDepositAccountId(),
                    sweptMinor,
                    wallet.getBalanceMinor(),
                    depositBalanceAfter,
                    wallet.getCurrency(),
                    auditId,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, idempotencyKey, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_J3_SWEEP, "DENIED", denied.getMessage(),
                    callerSubject, walletId, walletId, normTrace, now);
            saveIdempotencyDenial(scope, idempotencyKey, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(readOnly = true)
    public CbdcDashboardSummary getDashboardSummary(boolean dashboardEnabled) {
        if (!dashboardEnabled) {
            throw new CbdcJourneyException(503, "dashboard_disabled", "Digital Dirham business dashboard is disabled");
        }
        WalletAggregateRow wallets = walletRepository.summarizeWallets(LocalDate.now(clock.withZone(ZoneOffset.UTC)));
        CbdcDashboardSummary.LedgerSupplyRow ledgerSupply = ledgerEntryRepository.summarizeSupply();
        TransferAggregateRow transfers = p2pTransferRepository.summarizeTransfers();
        HitlAggregateRow hitl = hitlRepository.summarizeApprovals();
        AuditAggregateRow audits = auditRepository.summarizeDecisions();
        CbdcDashboardSummary.OutboxAggregateRow outboxHealth = outboxRepository.summarizeHealth();

        BigInteger totalMintedMinor = ledgerSupply.totalMintedMinor();
        BigInteger totalBurnedMinor = ledgerSupply.totalBurnedMinor();
        BigInteger driftMinor = totalMintedMinor.subtract(totalBurnedMinor).subtract(wallets.totalCirculationMinor());

        long totalAttempted = transfers.totalP2pCount() + audits.rejectedDecisionCount();
        long totalFailures = transfers.failedP2pCount() + audits.rejectedDecisionCount();
        int failureRateBps = totalAttempted == 0
                ? 0
                : (int) Math.min(10_000L, (totalFailures * 10_000L) / totalAttempted);

        return new CbdcDashboardSummary(
                new SupplySummary(
                        wallets.totalCirculationMinor(),
                        wallets.totalDepositSweptMinor(),
                        wallets.totalDailySpendMinor(),
                        totalMintedMinor,
                        totalBurnedMinor,
                        driftMinor
                ),
                new WalletTierSummary(
                        wallets.totalWallets(),
                        wallets.frozenWallets(),
                        wallets.tier1Count(),
                        wallets.tier2Count(),
                        wallets.tier3Count(),
                        wallets.tier4Count()
                ),
                new TransferSummary(
                        transfers.totalP2pCount(),
                        transfers.settledP2pCount(),
                        totalFailures,
                        transfers.totalP2pVolumeMinor(),
                        failureRateBps
                ),
                new GovernanceSummary(
                        hitl.pendingHitlCount(),
                        hitl.approvedHitlCount(),
                        audits.pvpSettlementCount(),
                        audits.freezeDecisionCount()
                ),
                new OperationalHealthSummary(
                        "UP",
                        true,
                        outboxHealth.pendingOrFailedCount(),
                        outboxHealth.publishedCount(),
                        audits.rejectedDecisionCount(),
                        failureRateBps
                ),
                Instant.now(clock)
        );
    }

    private String canonicalHash(Map<String, Object> canonical) {
        return CbdcTraceparentSupport.sha256Hex(toJson(new TreeMap<>(canonical)));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("JSON serialization failed", ex);
        }
    }

    private <T> T fromJson(String raw, Class<T> type) {
        try {
            return objectMapper.readValue(raw, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("JSON deserialization failed", ex);
        }
    }
}
