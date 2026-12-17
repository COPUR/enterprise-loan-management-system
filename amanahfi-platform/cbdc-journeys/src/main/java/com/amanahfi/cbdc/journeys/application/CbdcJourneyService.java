package com.amanahfi.cbdc.journeys.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDisbursementMode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcFreezeDecisionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIdempotencyRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransferResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlementResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyExecutionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuote;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuoteResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgePvpSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgePvpSettlementResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrIssueResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrPayment;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrPaymentResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDevice;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDeviceRegistrationResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineProvisionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineReconciliationRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineReconciliationResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineVoucher;
import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrowResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransferResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPaymentRail;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaMerchantClassification;
import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreening;
import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreeningResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisoryReportResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisorySnapshot;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristExitDefundResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWalletResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvp;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvpResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositConversionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositDirection;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTransferIdPolicy;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletFundingResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletSweepResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTierUpgradeResult;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcAuditDecisionRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcEnsembleCustodyGateway;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcHitlApprovalRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIdempotencyRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIncomingTransferRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcInterbankSettlementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJourneyMandateRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcKycRecordRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMbridgeCorridorGateway;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMbridgeFxQuoteRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMbridgePvpSettlementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMerchantQrCodeRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMerchantQrPaymentRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOfflineDeviceRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOfflineVoucherRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcProgrammableEscrowRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcG2pDisbursementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOutboxRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcP2pTransferRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcPrivacyPaymentRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcShariaClassificationRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcShariaScreeningRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcSupervisoryReportRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTokenisedAssetDvpRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTokenisedDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTokenisedDepositTransferRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTouristWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFundRateLimiter;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcPrivacyProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcShariaProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcSupervisoryProperties;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
    private final CbdcMerchantQrCodeRepository merchantQrCodeRepository;
    private final CbdcMerchantQrPaymentRepository merchantQrPaymentRepository;
    private final CbdcOfflineDeviceRepository offlineDeviceRepository;
    private final CbdcOfflineVoucherRepository offlineVoucherRepository;
    private final CbdcProgrammableEscrowRepository programmableEscrowRepository;
    private final CbdcG2pDisbursementRepository g2pDisbursementRepository;
    private final CbdcMbridgeFxQuoteRepository mbridgeFxQuoteRepository;
    private final CbdcMbridgePvpSettlementRepository mbridgePvpSettlementRepository;
    private final CbdcMbridgeCorridorGateway mbridgeCorridorGateway;
    private final CbdcTokenisedDepositAccountRepository tokenisedDepositAccountRepository;
    private final CbdcTokenisedDepositTransferRepository tokenisedDepositTransferRepository;
    private final CbdcTokenisedAssetDvpRepository tokenisedAssetDvpRepository;
    private final CbdcEnsembleCustodyGateway ensembleCustodyGateway;
    private final CbdcTouristWalletRepository touristWalletRepository;
    private final CbdcPrivacyPaymentRepository privacyPaymentRepository;
    private final CbdcInterbankSettlementRepository interbankSettlementRepository;
    private final CbdcSupervisoryReportRepository supervisoryReportRepository;
    private final CbdcShariaClassificationRepository shariaClassificationRepository;
    private final CbdcShariaScreeningRepository shariaScreeningRepository;
    private final CbdcOutboxRepository outboxRepository;
    private final CbdcTierLimitsProperties tierLimitsProperties;
    private final CbdcPrivacyProperties privacyProperties;
    private final CbdcSupervisoryProperties supervisoryProperties;
    private final CbdcShariaProperties shariaProperties;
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
            CbdcMerchantQrCodeRepository merchantQrCodeRepository,
            CbdcMerchantQrPaymentRepository merchantQrPaymentRepository,
            CbdcOfflineDeviceRepository offlineDeviceRepository,
            CbdcOfflineVoucherRepository offlineVoucherRepository,
            CbdcProgrammableEscrowRepository programmableEscrowRepository,
            CbdcG2pDisbursementRepository g2pDisbursementRepository,
            CbdcMbridgeFxQuoteRepository mbridgeFxQuoteRepository,
            CbdcMbridgePvpSettlementRepository mbridgePvpSettlementRepository,
            CbdcMbridgeCorridorGateway mbridgeCorridorGateway,
            CbdcTokenisedDepositAccountRepository tokenisedDepositAccountRepository,
            CbdcTokenisedDepositTransferRepository tokenisedDepositTransferRepository,
            CbdcTokenisedAssetDvpRepository tokenisedAssetDvpRepository,
            CbdcEnsembleCustodyGateway ensembleCustodyGateway,
            CbdcTouristWalletRepository touristWalletRepository,
            CbdcPrivacyPaymentRepository privacyPaymentRepository,
            CbdcInterbankSettlementRepository interbankSettlementRepository,
            CbdcSupervisoryReportRepository supervisoryReportRepository,
            CbdcShariaClassificationRepository shariaClassificationRepository,
            CbdcShariaScreeningRepository shariaScreeningRepository,
            CbdcOutboxRepository outboxRepository,
            CbdcTierLimitsProperties tierLimitsProperties,
            CbdcPrivacyProperties privacyProperties,
            CbdcSupervisoryProperties supervisoryProperties,
            CbdcShariaProperties shariaProperties,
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
        this.merchantQrCodeRepository = merchantQrCodeRepository;
        this.merchantQrPaymentRepository = merchantQrPaymentRepository;
        this.offlineDeviceRepository = offlineDeviceRepository;
        this.offlineVoucherRepository = offlineVoucherRepository;
        this.programmableEscrowRepository = programmableEscrowRepository;
        this.g2pDisbursementRepository = g2pDisbursementRepository;
        this.mbridgeFxQuoteRepository = mbridgeFxQuoteRepository;
        this.mbridgePvpSettlementRepository = mbridgePvpSettlementRepository;
        this.mbridgeCorridorGateway = mbridgeCorridorGateway;
        this.tokenisedDepositAccountRepository = tokenisedDepositAccountRepository;
        this.tokenisedDepositTransferRepository = tokenisedDepositTransferRepository;
        this.tokenisedAssetDvpRepository = tokenisedAssetDvpRepository;
        this.ensembleCustodyGateway = ensembleCustodyGateway;
        this.touristWalletRepository = touristWalletRepository;
        this.privacyPaymentRepository = privacyPaymentRepository;
        this.interbankSettlementRepository = interbankSettlementRepository;
        this.supervisoryReportRepository = supervisoryReportRepository;
        this.shariaClassificationRepository = shariaClassificationRepository;
        this.shariaScreeningRepository = shariaScreeningRepository;
        this.outboxRepository = outboxRepository;
        this.tierLimitsProperties = tierLimitsProperties;
        this.privacyProperties = privacyProperties;
        this.supervisoryProperties = supervisoryProperties;
        this.shariaProperties = shariaProperties;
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
        return upsertKycRecord(
                verifierSubject, holderSubject, status, verificationRef, null, null, null, idempotencyKey, traceparent
        );
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcKycRecord upsertKycRecord(
            String verifierSubject,
            String holderSubject,
            CbdcKycRecord.Status status,
            String verificationRef,
            String passportCountry,
            String passportNumber,
            String passportHash,
            String idempotencyKey,
            String traceparent
    ) {
        if (holderSubject == null || holderSubject.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "holderSubject is required");
        }
        String normalizedHolder = holderSubject.trim();
        PassportBinding passportBinding = resolvePassportBinding(passportCountry, passportNumber, passportHash);
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "UPSERT_KYC:" + normalizedHolder + ":" + verifierSubject;
        String reqHash = canonicalHash(Map.of(
                "holderSubject", normalizedHolder,
                "status", status.name(),
                "verificationRef", verificationRef.trim(),
                "passportCountry", passportBinding.country() == null ? "" : passportBinding.country(),
                "passportHash", passportBinding.hash() == null ? "" : passportBinding.hash()
        ));
        Optional<String> replayId = checkIdempotencyId(scope, idempotencyKey, reqHash, now);
        if (replayId.isPresent()) {
            return getKycRecord(replayId.get());
        }
        CbdcKycRecord record = kycRecordRepository.findBySubject(normalizedHolder)
                .map(existing -> {
                    existing.updateVerification(
                            status, verifierSubject, verificationRef,
                            passportBinding.country(), passportBinding.hash(), now
                    );
                    return existing;
                })
                .orElseGet(() -> new CbdcKycRecord(
                        normalizedHolder, status, verifierSubject, verificationRef,
                        passportBinding.country(), passportBinding.hash(), now, null
                ));
        CbdcKycRecord saved = kycRecordRepository.save(record);
        recordAudit(CbdcJourneyCode.CB_J1, "KYC_" + status.name(),
                "Trusted KYC record updated by " + verifierSubject + " ref=" + saved.getVerificationRef(),
                verifierSubject, normalizedHolder, normalizedHolder, normTrace, now);
        saveIdempotencySuccessRaw(scope, idempotencyKey, reqHash, saved.getSubject(), now);
        return saved;
    }

    private record PassportBinding(String country, String hash) {
    }

    private PassportBinding resolvePassportBinding(
            String passportCountry,
            String passportNumber,
            String passportHash
    ) {
        boolean hasCountry = passportCountry != null && !passportCountry.isBlank();
        boolean hasNumber = passportNumber != null && !passportNumber.isBlank();
        boolean hasHash = passportHash != null && !passportHash.isBlank();
        if (!hasCountry && !hasNumber && !hasHash) {
            return new PassportBinding(null, null);
        }
        if (!hasCountry || (!hasNumber && !hasHash)) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "passportCountry must be accompanied by passportNumber or passportHash");
        }
        String normCountry = CbdcTouristWallet.normalizeCountry(passportCountry);
        String computedHash = hasNumber ? CbdcTouristWallet.hashPassport(normCountry, passportNumber) : null;
        String normHash = null;
        if (hasHash) {
            String candidate = passportHash.trim().toLowerCase(java.util.Locale.ROOT);
            if (!candidate.matches("^[0-9a-f]{64}$")) {
                throw new CbdcJourneyException(400, "invalid_request",
                        "passportHash must be a 64-character lowercase SHA-256 hex digest");
            }
            if (computedHash != null && !MessageDigest.isEqual(
                    computedHash.getBytes(StandardCharsets.US_ASCII),
                    candidate.getBytes(StandardCharsets.US_ASCII)
            )) {
                throw new CbdcJourneyException(400, "invalid_request",
                        "passportHash does not match passportCountry and passportNumber");
            }
            normHash = candidate;
        } else {
            normHash = computedHash;
        }
        return new PassportBinding(normCountry, normHash);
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
            assertTouristActiveIfPresent(walletId, now);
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
            assertTouristActiveIfPresent(walletId, now);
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
            assertTouristActiveIfPresent(walletId, now);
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

        LockedWallets locked = lockDistinctWallets(normSource, normTarget);
        CbdcLedgerWallet sourceWallet = locked.source();
        CbdcLedgerWallet targetWallet = locked.target();
        CbdcDepositAccount linkedDeposit = locked.targetDeposit();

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
            assertTouristActiveForPairIfPresent(normSource, normTarget, now);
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
            assertTouristActiveIfPresent(sourceWalletId, now);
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
            if (rail == CbdcPaymentRail.OFFLINE_SYNC) {
                wallet.syncOfflineSpend(amountMinor);
            } else {
                var walletLimits = tierLimitsProperties.limitFor(wallet.getTier());
                wallet.debitForTransfer(
                        amountMinor, true, walletLimits.getPerTxCapMinor(), walletLimits.getDailyCapMinor(),
                        LocalDate.ofInstant(now, ZoneOffset.UTC));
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
            assertTouristActiveIfPresent(sourceWalletId, now);
            for (String recipientId : recipientWalletIds) {
                assertTouristActiveIfPresent(recipientId, now);
            }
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
            assertTouristActiveIfPresent(sourceWalletId, now);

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
            if (touristWalletRepository.findByWalletId(walletId).isPresent()) {
                throw new CbdcJourneyDeniedException(422, "tourist_wallet_tier_locked",
                        "Non-resident tourist wallets are pinned to TIER_1 and cannot be upgraded: " + walletId);
            }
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
            assertTouristActiveIfPresent(walletId, now);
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

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcMerchantQrIssueResult issueMerchantQr(
            String callerSubject,
            String merchantWalletId,
            String merchantId,
            CbdcMerchantQrCode.Channel channel,
            CbdcMerchantQrCode.QrType qrType,
            BigInteger amountMinor,
            String currency,
            Long ttlSeconds,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        long effectiveTtl = ttlSeconds == null ? 300L : ttlSeconds;
        if (effectiveTtl < 30L || effectiveTtl > 86_400L) {
            throw new CbdcJourneyException(400, "invalid_request", "ttlSeconds must be between 30 and 86400");
        }
        String normWalletId = merchantWalletId == null ? "" : merchantWalletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normWalletId);
        String normMerchantId = merchantId == null ? "" : merchantId.trim();
        String normCurr = currency == null ? "" : currency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "MERCHANT_QR_ISSUE:" + normWalletId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "merchantWalletId", normWalletId,
                "merchantId", normMerchantId,
                "channel", channel == null ? "" : channel.name(),
                "qrType", qrType == null ? "" : qrType.name(),
                "amountMinor", amountMinor == null ? "" : amountMinor.toString(),
                "currency", normCurr,
                "ttlSeconds", String.valueOf(effectiveTtl)
        ));
        Optional<CbdcMerchantQrIssueResult> replay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcMerchantQrIssueResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcLedgerWallet merchantWallet = requireWalletForUpdate(normWalletId);
        Optional<CbdcMerchantQrIssueResult> postLockReplay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcMerchantQrIssueResult.class);
        if (postLockReplay.isPresent()) {
            return postLockReplay.get().asReplay();
        }
        try {
            merchantWallet.assertOwnedBy(callerSubject);
            merchantWallet.assertActive();
            assertTouristActiveIfPresent(normWalletId, now);
            merchantWallet.assertCurrency(normCurr);
            String qrId = "MQR-" + UUID.randomUUID().toString().substring(0, 12);
            CbdcMerchantQrCode qr = CbdcMerchantQrCode.issue(
                    qrId, normWalletId, normMerchantId, channel, qrType,
                    amountMinor, normCurr, now, now.plusSeconds(effectiveTtl)
            );
            CbdcMerchantQrCode saved = merchantQrCodeRepository.save(qr);
            recordAudit(CbdcJourneyCode.CB_05, "APPROVED",
                    "Issued " + channel + "/" + qrType + " merchant QR " + saved.getQrId() + " for " + normMerchantId,
                    callerSubject, null, normWalletId, normTrace, now);
            CbdcMerchantQrIssueResult result = CbdcMerchantQrIssueResult.from(saved, false);
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_05, "DENIED", denied.getMessage(),
                    callerSubject, null, normWalletId, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(readOnly = true)
    public CbdcMerchantQrIssueResult getMerchantQrFor(String callerSubject, boolean isOperator, String qrId) {
        CbdcMerchantQrCode qr = merchantQrCodeRepository.findById(qrId)
                .orElseThrow(() -> new CbdcJourneyException(404, "qr_not_found", "Merchant QR code not found: " + qrId));
        if (!isOperator) {
            CbdcLedgerWallet wallet = walletRepository.findById(qr.getMerchantWalletId())
                    .orElseThrow(() -> new CbdcJourneyException(404, "wallet_not_found",
                            "Digital Dirham wallet not found: " + qr.getMerchantWalletId()));
            if (wallet.getOwner() == null || !wallet.getOwner().isSubject(callerSubject)) {
                throw new CbdcJourneyDeniedException(403, "wallet_ownership_violation",
                        "Authenticated caller does not own the merchant wallet");
            }
        }
        return CbdcMerchantQrIssueResult.from(qr, false);
    }

    public CbdcMerchantQrPaymentResult payMerchantQr(
            String callerSubject,
            String sourceWalletId,
            String qrPayload,
            BigInteger requestedAmountMinor,
            String currency,
            String transferId,
            String idempotencyKey,
            String traceparent
    ) {
        if (sourceWalletId == null || sourceWalletId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "sourceWalletId is required");
        }
        String normSource = sourceWalletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normSource);
        if (qrPayload == null || qrPayload.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_qr_payload", "qrPayload is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "currency is required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normQrPayload = qrPayload.trim();
        CbdcMerchantQrCode.ParsedPayload parsed = CbdcMerchantQrCode.parseAndVerify(normQrPayload);
        String normIdem = idempotencyKey.trim();
        String normPaymentId = CbdcTransferIdPolicy.normalize(
                (transferId == null || transferId.isBlank()) ? normIdem : transferId);
        String normCurr = currency.trim().toUpperCase();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_05_MQR_PAY:" + normSource + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "sourceWalletId", normSource,
                "qrId", parsed.qrId(),
                "qrPayloadHash", CbdcTraceparentSupport.sha256Hex(normQrPayload),
                "requestedAmountMinor", requestedAmountMinor == null ? "" : requestedAmountMinor.toString(),
                "currency", normCurr,
                "paymentId", normPaymentId
        ));
        try {
            return executeInTx(() -> executeMerchantQrPaymentTx(
                    callerSubject, normSource, normQrPayload, parsed, requestedAmountMinor, normCurr,
                    normPaymentId, normIdem, scope, reqHash, normTrace, now));
        } catch (DataIntegrityViolationException ex) {
            return recoverMerchantQrPayConflict(scope, normIdem, normSource, normPaymentId, reqHash, now);
        }
    }

    private CbdcMerchantQrPaymentResult executeMerchantQrPaymentTx(
            String callerSubject,
            String normSource,
            String normQrPayload,
            CbdcMerchantQrCode.ParsedPayload parsed,
            BigInteger requestedAmountMinor,
            String normCurr,
            String normPaymentId,
            String normIdem,
            String scope,
            String reqHash,
            String normTrace,
            Instant now
    ) {
        Optional<CbdcMerchantQrPaymentResult> idemReplay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcMerchantQrPaymentResult.class);
        if (idemReplay.isPresent()) {
            return idemReplay.get().asReplay();
        }
        Optional<CbdcMerchantQrPaymentResult> payReplay = checkMerchantQrPayReplay(
                normSource, normIdem, normPaymentId, reqHash);
        if (payReplay.isPresent()) {
            return payReplay.get();
        }

        CbdcMerchantQrCode qr = merchantQrCodeRepository.findByIdForUpdate(parsed.qrId())
                .orElseThrow(() -> new CbdcJourneyException(404, "qr_not_found",
                        "Merchant QR code not found: " + parsed.qrId()));
        if (!qr.getQrPayload().equals(normQrPayload)) {
            throw new CbdcJourneyException(400, "invalid_qr_payload",
                    "QR payload does not match authoritative issued merchant QR");
        }
        if (normSource.equals(qr.getMerchantWalletId())) {
            try {
                throw new CbdcJourneyDeniedException(422, "self_transfer_not_allowed",
                        "Source wallet and merchant wallet cannot be the same: " + normSource);
            } catch (CbdcJourneyDeniedException denied) {
                recordAudit(CbdcJourneyCode.CB_05, "DENIED", denied.getMessage(),
                        callerSubject, null, normSource, normTrace, now);
                saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                throw denied;
            }
        }

        LockedWallets locked = lockDistinctWallets(normSource, qr.getMerchantWalletId());
        CbdcLedgerWallet consumerWallet = locked.source();
        CbdcLedgerWallet merchantWallet = locked.target();
        CbdcDepositAccount linkedDeposit = locked.targetDeposit();

        Optional<CbdcMerchantQrPaymentResult> postLockIdem = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcMerchantQrPaymentResult.class);
        if (postLockIdem.isPresent()) {
            return postLockIdem.get().asReplay();
        }
        Optional<CbdcMerchantQrPaymentResult> postLockPay = checkMerchantQrPayReplay(
                normSource, normIdem, normPaymentId, reqHash);
        if (postLockPay.isPresent()) {
            return postLockPay.get();
        }

        try {
            consumerWallet.assertOwnedBy(callerSubject);
            consumerWallet.assertActiveForP2p("source");
            merchantWallet.assertActiveForP2p("target");
            assertTouristActiveForPairIfPresent(normSource, qr.getMerchantWalletId(), now);
            consumerWallet.assertCurrency(normCurr);
            merchantWallet.assertCurrency(normCurr);

            BigInteger payableMinor = qr.resolveAndValidatePayable(requestedAmountMinor, normCurr, now);
            var sourceLimits = tierLimitsProperties.limitFor(consumerWallet.getTier());
            consumerWallet.debitForTransfer(
                    payableMinor, true, sourceLimits.getPerTxCapMinor(), sourceLimits.getDailyCapMinor(),
                    LocalDate.ofInstant(now, ZoneOffset.UTC));

            BigInteger merchantMaxHolding = tierLimitsProperties.limitFor(merchantWallet.getTier()).getMaxHoldingMinor();
            BigInteger sweptMinor = merchantWallet.receiveIncomingWithSweep(payableMinor, merchantMaxHolding);
            BigInteger creditedMerchantMinor = payableMinor.subtract(sweptMinor);
            qr.markSettled();

            walletRepository.save(consumerWallet);
            walletRepository.save(merchantWallet);
            merchantQrCodeRepository.save(qr);

            String execId = "exec-mqr-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-mqd-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.MERCHANT_QR_DEBIT,
                    normSource,
                    null,
                    payableMinor,
                    normCurr,
                    consumerWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    normPaymentId
            ));
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-mqc-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.MERCHANT_QR_CREDIT,
                    merchantWallet.getWalletId(),
                    null,
                    creditedMerchantMinor,
                    normCurr,
                    merchantWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    normPaymentId
            ));
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositAccountRepository.save(linkedDeposit);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        merchantWallet.getWalletId(),
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        normCurr,
                        linkedDeposit.getBalanceMinor(),
                        normTrace,
                        now,
                        normPaymentId
                ));
            }

            String auditId = recordAudit(
                    CbdcJourneyCode.CB_05,
                    "APPROVED",
                    "Merchant QR payment " + normPaymentId + " settled (" + qr.getChannel() + "/" + qr.getQrType()
                            + ", merchant=" + qr.getMerchantId() + ", amount=" + payableMinor + ")",
                    callerSubject,
                    null,
                    normSource,
                    normTrace,
                    now
            );

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventName", "MerchantPaymentSettled");
            payload.put("journeyCode", "CB-05");
            payload.put("executionId", execId);
            payload.put("paymentId", normPaymentId);
            payload.put("qrId", qr.getQrId());
            payload.put("merchantId", qr.getMerchantId());
            payload.put("sourceWalletId", normSource);
            payload.put("merchantWalletId", merchantWallet.getWalletId());
            payload.put("channel", qr.getChannel().name());
            payload.put("qrType", qr.getQrType().name());
            payload.put("amountMinor", payableMinor.toString());
            payload.put("creditedMerchantMinor", creditedMerchantMinor.toString());
            payload.put("sweptToDepositMinor", sweptMinor.toString());
            payload.put("currency", normCurr);
            payload.put("status", "CONFIRMED");
            payload.put("occurredAt", now.toString());
            String eventId = appendOutbox("cbdc.merchant.payment.settled.v1",
                    "com.amanahfi.cbdc.merchant.payment.settled.v1", normSource, normTrace, now, payload);

            CbdcMerchantQrPaymentResult result = new CbdcMerchantQrPaymentResult(
                    normPaymentId,
                    execId,
                    qr.getQrId(),
                    qr.getMerchantId(),
                    normSource,
                    merchantWallet.getWalletId(),
                    qr.getChannel(),
                    qr.getQrType(),
                    payableMinor,
                    normCurr,
                    "CONFIRMED",
                    consumerWallet.getBalanceMinor(),
                    merchantWallet.getBalanceMinor(),
                    sweptMinor,
                    auditId,
                    eventId,
                    normTrace,
                    false,
                    now
            );
            merchantQrPaymentRepository.save(new CbdcMerchantQrPayment(
                    normPaymentId,
                    execId,
                    qr.getQrId(),
                    qr.getMerchantId(),
                    normSource,
                    merchantWallet.getWalletId(),
                    normIdem,
                    qr.getChannel(),
                    qr.getQrType(),
                    payableMinor,
                    sweptMinor,
                    normCurr,
                    "CONFIRMED",
                    auditId,
                    eventId,
                    normTrace,
                    reqHash,
                    toJson(result),
                    now
            ));
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_05, "DENIED", denied.getMessage(),
                    callerSubject, null, normSource, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    private CbdcMerchantQrPaymentResult recoverMerchantQrPayConflict(
            String scope,
            String normIdem,
            String normSource,
            String normPaymentId,
            String reqHash,
            Instant now
    ) {
        return executeInTx(() -> {
            Optional<CbdcMerchantQrPaymentResult> payReplay = checkMerchantQrPayReplay(
                    normSource, normIdem, normPaymentId, reqHash);
            if (payReplay.isPresent()) {
                return payReplay.get();
            }
            Optional<CbdcMerchantQrPaymentResult> idemReplay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcMerchantQrPaymentResult.class);
            if (idemReplay.isPresent()) {
                return idemReplay.get().asReplay();
            }
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Concurrent merchant QR payment or idempotency conflict for paymentId: " + normPaymentId);
        });
    }

    private Optional<CbdcMerchantQrPaymentResult> checkMerchantQrPayReplay(
            String sourceWalletId,
            String idempotencyKey,
            String paymentId,
            String reqHash
    ) {
        Optional<CbdcMerchantQrPayment> byId = merchantQrPaymentRepository.findByPaymentId(paymentId);
        if (byId.isPresent()) {
            CbdcMerchantQrPayment rec = byId.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "transferId already processed with different request payload: " + paymentId);
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcMerchantQrPaymentResult.class).asReplay());
        }
        Optional<CbdcMerchantQrPayment> bySourceIdem =
                merchantQrPaymentRepository.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey);
        if (bySourceIdem.isPresent()) {
            CbdcMerchantQrPayment rec = bySourceIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different request payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcMerchantQrPaymentResult.class).asReplay());
        }
        return Optional.empty();
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcOfflineDeviceRegistrationResult registerOfflineDevice(
            String callerSubject,
            String walletId,
            String deviceId,
            String publicKeyBase64,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normWalletId = walletId == null ? "" : walletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normWalletId);
        String normDeviceId = deviceId == null ? "" : deviceId.trim();
        String normPub = publicKeyBase64 == null ? "" : publicKeyBase64.trim();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "OFFLINE_DEV_REG:" + normWalletId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "walletId", normWalletId,
                "deviceId", normDeviceId,
                "publicKeyHash", CbdcTraceparentSupport.sha256Hex(normPub)
        ));
        Optional<CbdcOfflineDeviceRegistrationResult> replay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcOfflineDeviceRegistrationResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcLedgerWallet wallet = requireWalletForUpdate(normWalletId);
        Optional<CbdcOfflineDeviceRegistrationResult> postLock = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcOfflineDeviceRegistrationResult.class);
        if (postLock.isPresent()) {
            return postLock.get().asReplay();
        }
        try {
            wallet.assertOwnedBy(callerSubject);
            wallet.assertActive();
            assertTouristActiveIfPresent(normWalletId, now);
            if (offlineDeviceRepository.findByDeviceId(normDeviceId).isPresent()
                    || offlineDeviceRepository.findByWalletId(normWalletId).isPresent()) {
                throw new CbdcJourneyException(409, "offline_device_already_registered",
                        "Offline device or wallet already registered");
            }
            CbdcOfflineDevice device = CbdcOfflineDevice.register(normDeviceId, normWalletId, normPub, now);
            CbdcOfflineDevice saved = offlineDeviceRepository.save(device);
            recordAudit(CbdcJourneyCode.CB_06, "APPROVED",
                    "Registered offline secure-element device " + saved.getDeviceId() + " for wallet " + normWalletId,
                    callerSubject, null, normWalletId, normTrace, now);
            CbdcOfflineDeviceRegistrationResult result = CbdcOfflineDeviceRegistrationResult.from(saved, false);
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_06, "DENIED", denied.getMessage(),
                    callerSubject, null, normWalletId, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcOfflineProvisionResult provisionOfflineBalance(
            String callerSubject,
            String walletId,
            BigInteger amountMinor,
            String currency,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "currency is required");
        }
        String normWalletId = walletId == null ? "" : walletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normWalletId);
        String normCurr = currency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "OFFLINE_PROVISION:" + normWalletId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "walletId", normWalletId,
                "amountMinor", amountMinor == null ? "" : amountMinor.toString(),
                "currency", normCurr
        ));
        Optional<CbdcOfflineProvisionResult> replay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcOfflineProvisionResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcLedgerWallet wallet = requireWalletForUpdate(normWalletId);
        Optional<CbdcOfflineProvisionResult> postLock = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcOfflineProvisionResult.class);
        if (postLock.isPresent()) {
            return postLock.get().asReplay();
        }
        try {
            wallet.assertOwnedBy(callerSubject);
            wallet.assertActive();
            assertTouristActiveIfPresent(normWalletId, now);
            wallet.assertCurrency(normCurr);
            BigInteger offlineCap = tierLimitsProperties.limitFor(wallet.getTier()).getOfflineCapMinor();
            wallet.provisionOfflineBalance(amountMinor, offlineCap);
            walletRepository.save(wallet);

            String execId = "exec-offp-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-ofp-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.OFFLINE_PROVISION_DEBIT,
                    normWalletId,
                    null,
                    amountMinor,
                    normCurr,
                    wallet.getBalanceMinor(),
                    normTrace,
                    now,
                    execId
            ));
            String auditId = recordAudit(CbdcJourneyCode.CB_06, "APPROVED",
                    "Provisioned " + amountMinor + " " + normCurr + " into offline pocket for " + normWalletId,
                    callerSubject, null, normWalletId, normTrace, now);
            CbdcOfflineProvisionResult result = new CbdcOfflineProvisionResult(
                    execId,
                    normWalletId,
                    amountMinor,
                    wallet.getBalanceMinor(),
                    wallet.getOfflineBalanceMinor(),
                    offlineCap,
                    normCurr,
                    auditId,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_06, "DENIED", denied.getMessage(),
                    callerSubject, null, normWalletId, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    public CbdcOfflineReconciliationResult reconcileOfflineVoucher(
            String callerSubject,
            CbdcOfflineVoucher voucher,
            String idempotencyKey,
            String traceparent
    ) {
        if (voucher == null || voucher.voucherId() == null || voucher.voucherId().isBlank()
                || voucher.payerWalletId() == null || voucher.payerWalletId().isBlank()
                || voucher.payeeWalletId() == null || voucher.payeeWalletId().isBlank()
                || voucher.deviceId() == null || voucher.deviceId().isBlank()
                || voucher.currency() == null || voucher.currency().isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "All offline voucher fields are required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normPayer = voucher.payerWalletId().trim();
        fundRateLimiter.checkAndConsume(callerSubject, normPayer);
        String normVoucherId = CbdcTransferIdPolicy.normalize(voucher.voucherId());
        String normPayee = voucher.payeeWalletId().trim();
        String normDeviceId = voucher.deviceId().trim();
        String normCurr = voucher.currency().trim().toUpperCase();
        String normPrevHash = voucher.prevVoucherHash() == null ? "" : voucher.prevVoucherHash().trim();
        String normSig = voucher.signatureBase64() == null ? "" : voucher.signatureBase64().trim();
        CbdcOfflineVoucher normVoucher = new CbdcOfflineVoucher(
                normVoucherId, normPayer, normPayee, normDeviceId, voucher.counterNonce(),
                voucher.amountMinor(), normCurr, normPrevHash, normSig, voucher.issuedAt()
        );
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_06_OFFLINE_REC:" + normPayer + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "voucherId", normVoucherId,
                "payerWalletId", normPayer,
                "payeeWalletId", normPayee,
                "deviceId", normDeviceId,
                "counterNonce", String.valueOf(normVoucher.counterNonce()),
                "amountMinor", normVoucher.amountMinor() == null ? "" : normVoucher.amountMinor().toString(),
                "currency", normCurr,
                "prevVoucherHash", normPrevHash,
                "signatureHash", CbdcTraceparentSupport.sha256Hex(normSig),
                "issuedAt", normVoucher.issuedAt() == null ? "" : normVoucher.issuedAt().toString()
        ));
        try {
            return executeInTx(() -> executeOfflineReconcileTx(
                    callerSubject, normVoucher, normIdem, scope, reqHash, normTrace, now));
        } catch (DataIntegrityViolationException ex) {
            return recoverOfflineReconcileConflict(scope, normIdem, normPayer, normVoucherId, reqHash, now);
        }
    }

    private CbdcOfflineReconciliationResult executeOfflineReconcileTx(
            String callerSubject,
            CbdcOfflineVoucher voucher,
            String normIdem,
            String scope,
            String reqHash,
            String normTrace,
            Instant now
    ) {
        String normPayer = voucher.payerWalletId();
        String normPayee = voucher.payeeWalletId();
        String normVoucherId = voucher.voucherId();
        String normDeviceId = voucher.deviceId();
        String normCurr = voucher.currency();

        Optional<CbdcOfflineReconciliationResult> idemReplay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcOfflineReconciliationResult.class);
        if (idemReplay.isPresent()) {
            return idemReplay.get().asReplay();
        }
        Optional<CbdcOfflineReconciliationResult> vchReplay = checkOfflineVoucherReplay(
                normPayer, normIdem, normVoucherId, reqHash);
        if (vchReplay.isPresent()) {
            return vchReplay.get();
        }

        if (normPayer.equals(normPayee)) {
            CbdcJourneyDeniedException denied = new CbdcJourneyDeniedException(422, "self_transfer_not_allowed",
                    "Payer and payee wallet cannot be the same: " + normPayer);
            recordAudit(CbdcJourneyCode.CB_06, "DENIED", denied.getMessage(),
                    callerSubject, null, normPayer, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }

        CbdcOfflineDevice device = offlineDeviceRepository.findByDeviceIdForUpdate(normDeviceId)
                .orElseThrow(() -> new CbdcJourneyException(404, "offline_device_not_found",
                        "Offline device not found: " + normDeviceId));
        LockedWallets locked = lockDistinctWallets(normPayer, normPayee);
        CbdcLedgerWallet payerWallet = locked.source();
        CbdcLedgerWallet payeeWallet = locked.target();
        CbdcDepositAccount linkedDeposit = locked.targetDeposit();

        Optional<CbdcOfflineReconciliationResult> postLockIdem = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcOfflineReconciliationResult.class);
        if (postLockIdem.isPresent()) {
            return postLockIdem.get().asReplay();
        }
        Optional<CbdcOfflineReconciliationResult> postLockVch = checkOfflineVoucherReplay(
                normPayer, normIdem, normVoucherId, reqHash);
        if (postLockVch.isPresent()) {
            return postLockVch.get();
        }

        try {
            payerWallet.assertOwnedBy(callerSubject);
            voucher.verifySignature(device);
            payerWallet.assertCurrency(normCurr);
            payeeWallet.assertCurrency(normCurr);

            if (offlineVoucherRepository.findByVoucherId(normVoucherId).isPresent()
                    || voucher.counterNonce() <= device.getLastNonce()
                    || voucher.counterNonce() != device.getLastNonce() + 1
                    || !device.getLastVoucherHash().equals(voucher.prevVoucherHash())) {
                payerWallet.freezeForDoubleSpend("DOUBLE_SPEND_DETECTED:" + normVoucherId);
                walletRepository.save(payerWallet);
                String reason = "Offline double-spend detected for voucher " + normVoucherId
                        + " (device=" + normDeviceId + ", nonce=" + voucher.counterNonce()
                        + ", expected=" + (device.getLastNonce() + 1) + "); payer wallet auto-frozen";
                recordAudit(CbdcJourneyCode.CB_06, "FROZEN", reason,
                        callerSubject, null, normPayer, normTrace, now);
                CbdcJourneyDeniedException doubleSpend = new CbdcJourneyDeniedException(
                        409, "offline_double_spend_detected", reason);
                saveIdempotencyDenial(scope, normIdem, reqHash, doubleSpend, now);
                throw doubleSpend;
            }

            payerWallet.assertActiveForP2p("source");
            payeeWallet.assertActiveForP2p("target");
            assertTouristActiveForPairIfPresent(normPayer, normPayee, now);

            BigInteger payerDailyCap = tierLimitsProperties.limitFor(payerWallet.getTier()).getDailyCapMinor();
            payerWallet.consumeOfflineBalance(voucher.amountMinor(), payerDailyCap, LocalDate.ofInstant(now, ZoneOffset.UTC));
            device.acceptNextNonce(voucher.counterNonce(), voucher.prevVoucherHash(), voucher.voucherHash());

            BigInteger payeeMaxHolding = tierLimitsProperties.limitFor(payeeWallet.getTier()).getMaxHoldingMinor();
            BigInteger sweptMinor = payeeWallet.receiveIncomingWithSweep(voucher.amountMinor(), payeeMaxHolding);
            BigInteger creditedPayeeMinor = voucher.amountMinor().subtract(sweptMinor);

            offlineDeviceRepository.save(device);
            walletRepository.save(payerWallet);
            walletRepository.save(payeeWallet);

            String execId = "exec-offr-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-ord-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.OFFLINE_RECONCILE_DEBIT,
                    normPayer,
                    null,
                    voucher.amountMinor(),
                    normCurr,
                    payerWallet.getOfflineBalanceMinor(),
                    normTrace,
                    now,
                    normVoucherId
            ));
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-orc-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.OFFLINE_RECONCILE_CREDIT,
                    normPayee,
                    null,
                    creditedPayeeMinor,
                    normCurr,
                    payeeWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    normVoucherId
            ));
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositAccountRepository.save(linkedDeposit);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        normPayee,
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        normCurr,
                        linkedDeposit.getBalanceMinor(),
                        normTrace,
                        now,
                        normVoucherId
                ));
            }

            String auditId = recordAudit(
                    CbdcJourneyCode.CB_06,
                    "APPROVED",
                    "Offline voucher " + normVoucherId + " reconciled (device=" + normDeviceId
                            + ", nonce=" + voucher.counterNonce() + ", amount=" + voucher.amountMinor() + ")",
                    callerSubject,
                    null,
                    normPayer,
                    normTrace,
                    now
            );

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventName", "OfflineTxSynced");
            payload.put("journeyCode", "CB-06");
            payload.put("executionId", execId);
            payload.put("voucherId", normVoucherId);
            payload.put("payerWalletId", normPayer);
            payload.put("payeeWalletId", normPayee);
            payload.put("deviceId", normDeviceId);
            payload.put("counterNonce", voucher.counterNonce());
            payload.put("amountMinor", voucher.amountMinor().toString());
            payload.put("creditedPayeeMinor", creditedPayeeMinor.toString());
            payload.put("sweptToDepositMinor", sweptMinor.toString());
            payload.put("currency", normCurr);
            payload.put("status", "RECONCILED");
            payload.put("occurredAt", now.toString());
            String eventId = appendOutbox("cbdc.offline.synced.v1",
                    "com.amanahfi.cbdc.offline.synced.v1", normPayer, normTrace, now, payload);

            CbdcOfflineReconciliationResult result = new CbdcOfflineReconciliationResult(
                    normVoucherId,
                    execId,
                    normPayer,
                    normPayee,
                    normDeviceId,
                    voucher.counterNonce(),
                    voucher.amountMinor(),
                    normCurr,
                    "RECONCILED",
                    payerWallet.getOfflineBalanceMinor(),
                    payeeWallet.getBalanceMinor(),
                    sweptMinor,
                    auditId,
                    eventId,
                    normTrace,
                    false,
                    now
            );
            offlineVoucherRepository.save(new CbdcOfflineReconciliationRecord(
                    normVoucherId,
                    execId,
                    normPayer,
                    normPayee,
                    normDeviceId,
                    normIdem,
                    voucher.counterNonce(),
                    voucher.amountMinor(),
                    sweptMinor,
                    normCurr,
                    voucher.prevVoucherHash(),
                    voucher.voucherHash(),
                    voucher.signatureBase64(),
                    "RECONCILED",
                    auditId,
                    eventId,
                    normTrace,
                    reqHash,
                    toJson(result),
                    voucher.issuedAt(),
                    now
            ));
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            if (!"offline_double_spend_detected".equals(denied.code())) {
                recordAudit(CbdcJourneyCode.CB_06, "DENIED", denied.getMessage(),
                        callerSubject, null, normPayer, normTrace, now);
                saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            }
            throw denied;
        }
    }

    private CbdcOfflineReconciliationResult recoverOfflineReconcileConflict(
            String scope,
            String normIdem,
            String normPayer,
            String normVoucherId,
            String reqHash,
            Instant now
    ) {
        return executeInTx(() -> {
            Optional<CbdcOfflineReconciliationResult> vchReplay = checkOfflineVoucherReplay(
                    normPayer, normIdem, normVoucherId, reqHash);
            if (vchReplay.isPresent()) {
                return vchReplay.get();
            }
            Optional<CbdcOfflineReconciliationResult> idemReplay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcOfflineReconciliationResult.class);
            if (idemReplay.isPresent()) {
                return idemReplay.get().asReplay();
            }
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Concurrent offline reconciliation or double-spend conflict for voucherId: " + normVoucherId);
        });
    }

    private Optional<CbdcOfflineReconciliationResult> checkOfflineVoucherReplay(
            String payerWalletId,
            String idempotencyKey,
            String voucherId,
            String reqHash
    ) {
        Optional<CbdcOfflineReconciliationRecord> bySourceIdem =
                offlineVoucherRepository.findByPayerWalletIdAndIdempotencyKey(payerWalletId, idempotencyKey);
        if (bySourceIdem.isPresent()) {
            CbdcOfflineReconciliationRecord rec = bySourceIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different offline voucher payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcOfflineReconciliationResult.class).asReplay());
        }
        return Optional.empty();
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcProgrammableEscrowResult lockProgrammableEscrow(
            String callerSubject,
            String sourceWalletId,
            String beneficiaryWalletId,
            CbdcProgrammableEscrow.ProgramKind programKind,
            String conditionType,
            String allowedMerchantCategory,
            BigInteger amountMinor,
            String currency,
            Long ttlSeconds,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        long effectiveTtl = ttlSeconds == null ? 3600L : ttlSeconds;
        if (effectiveTtl < 30L || effectiveTtl > 86_400L) {
            throw new CbdcJourneyException(400, "invalid_request", "ttlSeconds must be between 30 and 86400");
        }
        String normSource = sourceWalletId == null ? "" : sourceWalletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normSource);
        String normBen = beneficiaryWalletId == null ? "" : beneficiaryWalletId.trim();
        String normCurr = currency == null ? "" : currency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_07_ESC_LOCK:" + normSource + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "sourceWalletId", normSource,
                "beneficiaryWalletId", normBen,
                "programKind", programKind == null ? "" : programKind.name(),
                "conditionType", conditionType == null ? "" : conditionType.trim(),
                "allowedMerchantCategory", allowedMerchantCategory == null ? "" : allowedMerchantCategory.trim().toUpperCase(),
                "amountMinor", amountMinor == null ? "" : amountMinor.toString(),
                "currency", normCurr,
                "ttlSeconds", String.valueOf(effectiveTtl)
        ));
        Optional<CbdcProgrammableEscrowResult> replay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcProgrammableEscrowResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        if (normSource.equals(normBen)) {
            CbdcJourneyDeniedException denied = new CbdcJourneyDeniedException(422, "self_transfer_not_allowed",
                    "Source wallet and beneficiary wallet cannot be the same: " + normSource);
            recordAudit(CbdcJourneyCode.CB_07, "DENIED", denied.getMessage(),
                    callerSubject, null, normSource, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
        LockedWallets locked = lockDistinctWallets(normSource, normBen);
        CbdcLedgerWallet sourceWallet = locked.source();
        CbdcLedgerWallet benWallet = locked.target();
        Optional<CbdcProgrammableEscrowResult> postLock = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcProgrammableEscrowResult.class);
        if (postLock.isPresent()) {
            return postLock.get().asReplay();
        }
        try {
            sourceWallet.assertOwnedBy(callerSubject);
            sourceWallet.assertActiveForP2p("source");
            benWallet.assertActiveForP2p("target");
            assertTouristActiveForPairIfPresent(normSource, normBen, now);
            sourceWallet.assertCurrency(normCurr);
            benWallet.assertCurrency(normCurr);

            var limits = tierLimitsProperties.limitFor(sourceWallet.getTier());
            sourceWallet.debitForTransfer(
                    amountMinor, true, limits.getPerTxCapMinor(), limits.getDailyCapMinor(),
                    LocalDate.ofInstant(now, ZoneOffset.UTC));
            String escrowId = "ESC-" + UUID.randomUUID().toString().substring(0, 12);
            CbdcProgrammableEscrow escrow = CbdcProgrammableEscrow.createLocked(
                    escrowId, normSource, normBen, programKind, conditionType, allowedMerchantCategory,
                    amountMinor, normCurr, now, now.plusSeconds(effectiveTtl));
            walletRepository.save(sourceWallet);
            programmableEscrowRepository.save(escrow);

            String execId = "exec-esl-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-esl-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.ESCROW_LOCK_DEBIT,
                    normSource,
                    null,
                    amountMinor,
                    normCurr,
                    sourceWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    escrowId
            ));
            String auditId = recordAudit(CbdcJourneyCode.CB_07, "APPROVED",
                    "Locked " + amountMinor + " " + normCurr + " in " + programKind + " escrow " + escrowId,
                    callerSubject, null, normSource, normTrace, now);
            CbdcProgrammableEscrowResult result = new CbdcProgrammableEscrowResult(
                    escrow.getEscrowId(),
                    execId,
                    escrow.getSourceWalletId(),
                    escrow.getBeneficiaryWalletId(),
                    escrow.getProgramKind(),
                    escrow.getConditionType(),
                    escrow.getAllowedMerchantCategory(),
                    escrow.getAmountMinor(),
                    BigInteger.ZERO,
                    escrow.getCurrency(),
                    escrow.getStatus(),
                    sourceWallet.getBalanceMinor(),
                    benWallet.getBalanceMinor(),
                    auditId,
                    null,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_07, "DENIED", denied.getMessage(),
                    callerSubject, null, normSource, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcProgrammableEscrowResult releaseProgrammableEscrow(
            String callerSubject,
            String escrowId,
            boolean conditionMet,
            String merchantCategory,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normEscrowId = escrowId == null ? "" : escrowId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normEscrowId);
        String normCat = merchantCategory == null ? null : merchantCategory.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_07_ESC_REL:" + normEscrowId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "escrowId", normEscrowId,
                "conditionMet", String.valueOf(conditionMet),
                "merchantCategory", normCat == null ? "" : normCat
        ));
        Optional<CbdcProgrammableEscrowResult> replay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcProgrammableEscrowResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcProgrammableEscrow escrow = programmableEscrowRepository.findByIdForUpdate(normEscrowId)
                .orElseThrow(() -> new CbdcJourneyException(404, "escrow_not_found",
                        "Programmable escrow not found: " + normEscrowId));
        LockedWallets locked = lockDistinctWallets(escrow.getSourceWalletId(), escrow.getBeneficiaryWalletId());
        CbdcLedgerWallet sourceWallet = locked.source();
        CbdcLedgerWallet benWallet = locked.target();
        CbdcDepositAccount linkedDeposit = locked.targetDeposit();
        Optional<CbdcProgrammableEscrowResult> postLock = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcProgrammableEscrowResult.class);
        if (postLock.isPresent()) {
            return postLock.get().asReplay();
        }
        try {
            sourceWallet.assertOwnedBy(callerSubject);
            benWallet.assertActiveForP2p("target");
            assertTouristActiveIfPresent(escrow.getBeneficiaryWalletId(), now);
            if (linkedDeposit != null) {
                linkedDeposit.assertCurrency(escrow.getCurrency());
            }
            escrow.release(conditionMet, normCat, now);

            BigInteger benMaxHolding = tierLimitsProperties.limitFor(benWallet.getTier()).getMaxHoldingMinor();
            BigInteger sweptMinor = benWallet.receiveIncomingWithSweep(escrow.getAmountMinor(), benMaxHolding);
            BigInteger creditedBenMinor = escrow.getAmountMinor().subtract(sweptMinor);

            walletRepository.save(benWallet);
            programmableEscrowRepository.save(escrow);

            String execId = "exec-esr-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-esr-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.ESCROW_RELEASE_CREDIT,
                    benWallet.getWalletId(),
                    null,
                    creditedBenMinor,
                    escrow.getCurrency(),
                    benWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    escrow.getEscrowId()
            ));
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositAccountRepository.save(linkedDeposit);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        benWallet.getWalletId(),
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        escrow.getCurrency(),
                        linkedDeposit.getBalanceMinor(),
                        normTrace,
                        now,
                        escrow.getEscrowId()
                ));
            }
            String auditId = recordAudit(CbdcJourneyCode.CB_07, "APPROVED",
                    "Released programmable escrow " + escrow.getEscrowId() + " to " + benWallet.getWalletId(),
                    callerSubject, null, escrow.getSourceWalletId(), normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventName", "ConditionalPaymentReleased");
            payload.put("journeyCode", "CB-07");
            payload.put("executionId", execId);
            payload.put("escrowId", escrow.getEscrowId());
            payload.put("sourceWalletId", escrow.getSourceWalletId());
            payload.put("beneficiaryWalletId", escrow.getBeneficiaryWalletId());
            payload.put("programKind", escrow.getProgramKind().name());
            payload.put("amountMinor", escrow.getAmountMinor().toString());
            payload.put("creditedBeneficiaryMinor", creditedBenMinor.toString());
            payload.put("sweptToDepositMinor", sweptMinor.toString());
            payload.put("currency", escrow.getCurrency());
            payload.put("status", escrow.getStatus().name());
            payload.put("occurredAt", now.toString());
            String eventId = appendOutbox("cbdc.conditional.payment.released.v1",
                    "com.amanahfi.cbdc.conditional.payment.released.v1", escrow.getSourceWalletId(), normTrace, now, payload);

            CbdcProgrammableEscrowResult result = new CbdcProgrammableEscrowResult(
                    escrow.getEscrowId(),
                    execId,
                    escrow.getSourceWalletId(),
                    escrow.getBeneficiaryWalletId(),
                    escrow.getProgramKind(),
                    escrow.getConditionType(),
                    escrow.getAllowedMerchantCategory(),
                    escrow.getAmountMinor(),
                    sweptMinor,
                    escrow.getCurrency(),
                    escrow.getStatus(),
                    sourceWallet.getBalanceMinor(),
                    benWallet.getBalanceMinor(),
                    auditId,
                    eventId,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_07, "DENIED", denied.getMessage(),
                    callerSubject, null, escrow.getSourceWalletId(), normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    @Transactional(noRollbackFor = CbdcJourneyDeniedException.class)
    public CbdcProgrammableEscrowResult refundProgrammableEscrow(
            String callerSubject,
            String escrowId,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normEscrowId = escrowId == null ? "" : escrowId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normEscrowId);
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_07_ESC_REF:" + normEscrowId + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of("escrowId", normEscrowId, "action", "REFUND"));
        Optional<CbdcProgrammableEscrowResult> replay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcProgrammableEscrowResult.class);
        if (replay.isPresent()) {
            return replay.get().asReplay();
        }
        CbdcProgrammableEscrow escrow = programmableEscrowRepository.findByIdForUpdate(normEscrowId)
                .orElseThrow(() -> new CbdcJourneyException(404, "escrow_not_found",
                        "Programmable escrow not found: " + normEscrowId));
        CbdcLedgerWallet sourceWallet = requireWalletForUpdate(escrow.getSourceWalletId());
        CbdcDepositAccount linkedDeposit = sourceWallet.hasLinkedDepositAccount()
                ? depositAccountRepository.findByIdForUpdate(sourceWallet.getLinkedDepositAccountId())
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                        "Linked deposit account not found: " + sourceWallet.getLinkedDepositAccountId()))
                : null;
        Optional<CbdcProgrammableEscrowResult> postLock = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcProgrammableEscrowResult.class);
        if (postLock.isPresent()) {
            return postLock.get().asReplay();
        }
        try {
            sourceWallet.assertOwnedBy(callerSubject);
            sourceWallet.assertActive();
            assertTouristActiveIfPresent(sourceWallet.getWalletId(), now);
            if (linkedDeposit != null) {
                linkedDeposit.assertCurrency(escrow.getCurrency());
            }
            escrow.refund(now);
            BigInteger srcMaxHolding = tierLimitsProperties.limitFor(sourceWallet.getTier()).getMaxHoldingMinor();
            BigInteger sweptMinor = sourceWallet.receiveIncomingWithSweep(escrow.getAmountMinor(), srcMaxHolding);
            BigInteger creditedMinor = escrow.getAmountMinor().subtract(sweptMinor);

            walletRepository.save(sourceWallet);
            programmableEscrowRepository.save(escrow);
            String execId = "exec-esf-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-esf-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.ESCROW_REFUND_CREDIT,
                    sourceWallet.getWalletId(),
                    null,
                    creditedMinor,
                    escrow.getCurrency(),
                    sourceWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    escrow.getEscrowId()
            ));
            if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                linkedDeposit.credit(sweptMinor);
                depositAccountRepository.save(linkedDeposit);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                        sourceWallet.getWalletId(),
                        linkedDeposit.getDepositAccountId(),
                        sweptMinor,
                        escrow.getCurrency(),
                        linkedDeposit.getBalanceMinor(),
                        normTrace,
                        now,
                        escrow.getEscrowId()
                ));
            }
            String auditId = recordAudit(CbdcJourneyCode.CB_07, "APPROVED",
                    "Refunded programmable escrow " + escrow.getEscrowId() + " to " + sourceWallet.getWalletId(),
                    callerSubject, null, sourceWallet.getWalletId(), normTrace, now);
            CbdcProgrammableEscrowResult result = new CbdcProgrammableEscrowResult(
                    escrow.getEscrowId(),
                    execId,
                    escrow.getSourceWalletId(),
                    escrow.getBeneficiaryWalletId(),
                    escrow.getProgramKind(),
                    escrow.getConditionType(),
                    escrow.getAllowedMerchantCategory(),
                    escrow.getAmountMinor(),
                    sweptMinor,
                    escrow.getCurrency(),
                    escrow.getStatus(),
                    sourceWallet.getBalanceMinor(),
                    null,
                    auditId,
                    null,
                    normTrace,
                    false,
                    now
            );
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_07, "DENIED", denied.getMessage(),
                    callerSubject, null, sourceWallet.getWalletId(), normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    public CbdcG2pDisbursement.Result disburseG2pBatch(
            String callerSubject,
            String sourceWalletId,
            String batchId,
            CbdcG2pDisbursement.ProgramType programType,
            String currency,
            List<CbdcG2pDisbursement.Allocation> allocations,
            String idempotencyKey,
            String traceparent
    ) {
        if (sourceWalletId == null || sourceWalletId.isBlank() || programType == null
                || currency == null || currency.isBlank() || allocations == null || allocations.isEmpty() || allocations.size() > 100) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "sourceWalletId, programType, currency, and 1..100 allocations are required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key", "Idempotency-Key header (>= 8 chars) is required");
        }
        String normSource = sourceWalletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normSource);
        String normIdem = idempotencyKey.trim();
        String normBatchId = CbdcTransferIdPolicy.normalize(
                (batchId == null || batchId.isBlank()) ? normIdem : batchId);
        String normCurr = currency.trim().toUpperCase();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        List<CbdcG2pDisbursement.Allocation> normAllocations = new ArrayList<>(allocations.size());
        Set<String> seenRecipients = new TreeSet<>();
        BigInteger totalDisbursed = BigInteger.ZERO;
        for (var a : allocations) {
            if (a == null || a.recipientWalletId() == null || a.recipientWalletId().isBlank()
                    || a.amountMinor() == null || a.amountMinor().compareTo(BigInteger.ZERO) <= 0) {
                throw new CbdcJourneyException(400, "invalid_amount", "Each G2P allocation needs recipientWalletId and positive amountMinor");
            }
            String rId = a.recipientWalletId().trim();
            if (!seenRecipients.add(rId)) {
                throw new CbdcJourneyException(400, "duplicate_recipient", "Duplicate recipientWalletId in batch: " + rId);
            }
            normAllocations.add(new CbdcG2pDisbursement.Allocation(rId, a.amountMinor()));
            totalDisbursed = totalDisbursed.add(a.amountMinor());
        }
        String scope = "CB_08_G2P:" + normSource + ":" + callerSubject;
        String reqHash = canonicalHash(Map.of(
                "sourceWalletId", normSource,
                "batchId", normBatchId,
                "programType", programType.name(),
                "currency", normCurr,
                "allocations", toJson(normAllocations)
        ));
        BigInteger finalTotal = totalDisbursed;
        try {
            return executeInTx(() -> executeG2pBatchTx(
                    callerSubject, normSource, normBatchId, programType, normCurr,
                    normAllocations, finalTotal, normIdem, scope, reqHash, normTrace, now));
        } catch (DataIntegrityViolationException ex) {
            return recoverG2pConflict(scope, normIdem, normSource, normBatchId, reqHash, now);
        }
    }

    private CbdcG2pDisbursement.Result executeG2pBatchTx(
            String callerSubject,
            String normSource,
            String normBatchId,
            CbdcG2pDisbursement.ProgramType programType,
            String normCurr,
            List<CbdcG2pDisbursement.Allocation> allocations,
            BigInteger totalDisbursed,
            String normIdem,
            String scope,
            String reqHash,
            String normTrace,
            Instant now
    ) {
        Optional<CbdcG2pDisbursement.Result> idemReplay = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcG2pDisbursement.Result.class);
        if (idemReplay.isPresent()) {
            return idemReplay.get().asReplay();
        }
        Optional<CbdcG2pDisbursement.Result> batchReplay = checkG2pReplay(
                normSource, normIdem, normBatchId, reqHash);
        if (batchReplay.isPresent()) {
            return batchReplay.get();
        }
        for (var a : allocations) {
            if (normSource.equals(a.recipientWalletId())) {
                CbdcJourneyDeniedException denied = new CbdcJourneyDeniedException(422, "self_disbursement_not_allowed",
                        "Disbursement recipient cannot equal sourceWalletId: " + normSource);
                recordAudit(CbdcJourneyCode.CB_08, "DENIED", denied.getMessage(),
                        callerSubject, null, normSource, normTrace, now);
                saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                throw denied;
            }
        }
        TreeSet<String> sortedWalletIds = new TreeSet<>();
        sortedWalletIds.add(normSource);
        for (var a : allocations) {
            sortedWalletIds.add(a.recipientWalletId());
        }
        Map<String, CbdcLedgerWallet> lockedWallets = new LinkedHashMap<>();
        for (String wId : sortedWalletIds) {
            lockedWallets.put(wId, requireWalletForUpdate(wId));
        }
        TreeSet<String> sortedDepositIds = new TreeSet<>();
        for (var a : allocations) {
            CbdcLedgerWallet w = lockedWallets.get(a.recipientWalletId());
            if (w.hasLinkedDepositAccount()) {
                sortedDepositIds.add(w.getLinkedDepositAccountId());
            }
        }
        Map<String, CbdcDepositAccount> lockedDeposits = new LinkedHashMap<>();
        for (String dId : sortedDepositIds) {
            lockedDeposits.put(dId, depositAccountRepository.findByIdForUpdate(dId)
                    .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                            "Linked deposit account not found: " + dId)));
        }

        Optional<CbdcG2pDisbursement.Result> postLockIdem = checkIdempotency(
                scope, normIdem, reqHash, now, CbdcG2pDisbursement.Result.class);
        if (postLockIdem.isPresent()) {
            return postLockIdem.get().asReplay();
        }
        Optional<CbdcG2pDisbursement.Result> postLockBatch = checkG2pReplay(
                normSource, normIdem, normBatchId, reqHash);
        if (postLockBatch.isPresent()) {
            return postLockBatch.get();
        }

        CbdcLedgerWallet sourceWallet = lockedWallets.get(normSource);
        try {
            sourceWallet.assertOwnedBy(callerSubject);
            sourceWallet.assertActiveForP2p("source");
            assertTouristActiveIfPresent(normSource, now);
            sourceWallet.assertCurrency(normCurr);
            if (sourceWallet.getBalanceMinor().compareTo(totalDisbursed) < 0) {
                throw new CbdcJourneyDeniedException(422, "insufficient_cbdc_balance",
                        "Insufficient Digital Dirham balance for G2P batch disbursement");
            }
            for (var a : allocations) {
                CbdcLedgerWallet target = lockedWallets.get(a.recipientWalletId());
                target.assertActiveForP2p("target");
                assertTouristActiveIfPresent(a.recipientWalletId(), now);
                target.assertCurrency(normCurr);
                BigInteger targetMax = tierLimitsProperties.limitFor(target.getTier()).getMaxHoldingMinor();
                if (target.getBalanceMinor().add(a.amountMinor()).compareTo(targetMax) > 0) {
                    if (!target.hasLinkedDepositAccount()) {
                        throw new CbdcJourneyDeniedException(422, "no_linked_deposit_account",
                                "Wallet " + target.getWalletId() + " has no linked deposit account to sweep excess");
                    }
                    lockedDeposits.get(target.getLinkedDepositAccountId()).assertCurrency(normCurr);
                }
            }
            sourceWallet.debitForTransfer(totalDisbursed, false);
            walletRepository.save(sourceWallet);

            String execId = "exec-g2p-" + UUID.randomUUID().toString().substring(0, 10);
            ledgerEntryRepository.save(new CbdcLedgerEntry(
                    "ent-gpd-" + UUID.randomUUID().toString().substring(0, 12),
                    execId,
                    CbdcLedgerEntry.EntryType.G2P_PAYROLL_DEBIT,
                    normSource,
                    null,
                    totalDisbursed,
                    normCurr,
                    sourceWallet.getBalanceMinor(),
                    normTrace,
                    now,
                    normBatchId
            ));

            BigInteger totalSwept = BigInteger.ZERO;
            List<CbdcG2pDisbursement.ItemOutcome> outcomes = new ArrayList<>(allocations.size());
            for (var a : allocations) {
                CbdcLedgerWallet target = lockedWallets.get(a.recipientWalletId());
                BigInteger targetMax = tierLimitsProperties.limitFor(target.getTier()).getMaxHoldingMinor();
                BigInteger swept = target.receiveIncomingWithSweep(a.amountMinor(), targetMax);
                BigInteger credited = a.amountMinor().subtract(swept);
                totalSwept = totalSwept.add(swept);
                walletRepository.save(target);
                ledgerEntryRepository.save(new CbdcLedgerEntry(
                        "ent-gpc-" + UUID.randomUUID().toString().substring(0, 12),
                        execId,
                        CbdcLedgerEntry.EntryType.G2P_PAYROLL_CREDIT,
                        target.getWalletId(),
                        null,
                        credited,
                        normCurr,
                        target.getBalanceMinor(),
                        normTrace,
                        now,
                        normBatchId
                ));
                if (swept.compareTo(BigInteger.ZERO) > 0 && target.hasLinkedDepositAccount()) {
                    CbdcDepositAccount dep = lockedDeposits.get(target.getLinkedDepositAccountId());
                    dep.credit(swept);
                    depositAccountRepository.save(dep);
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                            execId,
                            CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                            target.getWalletId(),
                            dep.getDepositAccountId(),
                            swept,
                            normCurr,
                            dep.getBalanceMinor(),
                            normTrace,
                            now,
                            normBatchId
                    ));
                }
                outcomes.add(new CbdcG2pDisbursement.ItemOutcome(
                        target.getWalletId(), credited, swept, target.getBalanceMinor()));
            }

            String auditId = recordAudit(CbdcJourneyCode.CB_08, "APPROVED",
                    "Disbursed " + programType + " G2P batch " + normBatchId + " to "
                            + allocations.size() + " recipients totaling " + totalDisbursed + " " + normCurr,
                    callerSubject, null, normSource, normTrace, now);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventName", "G2PDisbursed");
            payload.put("journeyCode", "CB-08");
            payload.put("executionId", execId);
            payload.put("batchId", normBatchId);
            payload.put("sourceWalletId", normSource);
            payload.put("programType", programType.name());
            payload.put("recipientCount", allocations.size());
            payload.put("totalDisbursedMinor", totalDisbursed.toString());
            payload.put("totalSweptMinor", totalSwept.toString());
            payload.put("currency", normCurr);
            payload.put("status", "DISBURSED");
            payload.put("occurredAt", now.toString());
            String eventId = appendOutbox("cbdc.g2p.disbursed.v1",
                    "com.amanahfi.cbdc.g2p.disbursed.v1", normSource, normTrace, now, payload);

            CbdcG2pDisbursement.Result result = new CbdcG2pDisbursement.Result(
                    normBatchId,
                    execId,
                    normSource,
                    programType,
                    allocations.size(),
                    totalDisbursed,
                    totalSwept,
                    sourceWallet.getBalanceMinor(),
                    normCurr,
                    "DISBURSED",
                    outcomes,
                    auditId,
                    eventId,
                    normTrace,
                    false,
                    now
            );
            g2pDisbursementRepository.save(new CbdcG2pDisbursement(
                    normBatchId,
                    execId,
                    normSource,
                    programType,
                    normIdem,
                    allocations.size(),
                    totalDisbursed,
                    totalSwept,
                    normCurr,
                    "DISBURSED",
                    auditId,
                    eventId,
                    normTrace,
                    reqHash,
                    toJson(result),
                    now
            ));
            saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
            return result;
        } catch (CbdcJourneyDeniedException denied) {
            recordAudit(CbdcJourneyCode.CB_08, "DENIED", denied.getMessage(),
                    callerSubject, null, normSource, normTrace, now);
            saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
            throw denied;
        }
    }

    private CbdcG2pDisbursement.Result recoverG2pConflict(
            String scope,
            String normIdem,
            String normSource,
            String normBatchId,
            String reqHash,
            Instant now
    ) {
        return executeInTx(() -> {
            Optional<CbdcG2pDisbursement.Result> batchReplay = checkG2pReplay(
                    normSource, normIdem, normBatchId, reqHash);
            if (batchReplay.isPresent()) {
                return batchReplay.get();
            }
            Optional<CbdcG2pDisbursement.Result> idemReplay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcG2pDisbursement.Result.class);
            if (idemReplay.isPresent()) {
                return idemReplay.get().asReplay();
            }
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Concurrent G2P disbursement or idempotency conflict for batchId: " + normBatchId);
        });
    }

    public CbdcMbridgeFxQuoteResult issueMbridgeFxQuote(
            String callerSubject,
            String walletId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            Integer ttlSeconds,
            String idempotencyKey,
            String traceparent
    ) {
        if (walletId == null || walletId.isBlank() || corridor == null || corridor.isBlank()
                || sourceCurrency == null || sourceCurrency.isBlank()
                || targetCurrency == null || targetCurrency.isBlank()
                || sourceAmountMinor == null || sourceAmountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "walletId, corridor, currencies, and positive sourceAmountMinor are required");
        }
        int effectiveTtl = ttlSeconds == null ? 120 : ttlSeconds;
        if (effectiveTtl < 30 || effectiveTtl > 86_400) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "ttlSeconds must be between 30 and 86400");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (>= 8 chars) is required");
        }
        String normWallet = walletId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normWallet);
        String normCorridor = corridor.trim().toUpperCase();
        String normSrc = sourceCurrency.trim().toUpperCase();
        String normTgt = targetCurrency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_09_FXQ:" + CbdcTraceparentSupport.sha256Hex(normWallet + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "walletId", normWallet,
                "corridor", normCorridor,
                "sourceCurrency", normSrc,
                "targetCurrency", normTgt,
                "sourceAmountMinor", sourceAmountMinor.toString(),
                "ttlSeconds", effectiveTtl
        ));
        try {
            return executeInTx(() -> {
                CbdcLedgerWallet wallet = requireWalletForUpdate(normWallet);
                try {
                    wallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_09, "DENIED", denied.getMessage(),
                            callerSubject, null, normWallet, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
                Optional<CbdcMbridgeFxQuoteResult> postLock = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcMbridgeFxQuoteResult.class);
                if (postLock.isPresent()) {
                    return postLock.get().asReplay();
                }
                try {
                    wallet.assertActive();
                    assertTouristActiveIfPresent(normWallet, now);
                    wallet.assertCurrency(normSrc);
                    long fxRateBps = mbridgeCorridorGateway.quoteFxRateBps(normCorridor, normSrc, normTgt);
                    String quoteId = "fxq-" + UUID.randomUUID().toString().substring(0, 12);
                    CbdcMbridgeFxQuote quote = CbdcMbridgeFxQuote.issue(
                            quoteId,
                            normWallet,
                            normCorridor,
                            normSrc,
                            normTgt,
                            sourceAmountMinor,
                            fxRateBps,
                            now,
                            now.plusSeconds(effectiveTtl)
                    );
                    mbridgeFxQuoteRepository.save(quote);
                    CbdcMbridgeFxQuoteResult result = CbdcMbridgeFxQuoteResult.from(quote, false);
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_09, "DENIED", denied.getMessage(),
                            callerSubject, null, normWallet, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                CbdcLedgerWallet wallet = requireWalletForUpdate(normWallet);
                wallet.assertOwnedBy(callerSubject);
                return checkIdempotency(scope, normIdem, reqHash, now, CbdcMbridgeFxQuoteResult.class)
                        .map(CbdcMbridgeFxQuoteResult::asReplay)
                        .orElseThrow(() -> new CbdcJourneyException(409, "idempotency_conflict",
                                "Concurrent FX quote idempotency conflict"));
            });
        }
    }

    public CbdcMbridgePvpSettlementResult settleMbridgePvp(
            String callerSubject,
            String quoteId,
            String sourceWalletId,
            String targetParticipantId,
            boolean sanctionsHit,
            String idempotencyKey,
            String traceparent
    ) {
        if (quoteId == null || quoteId.isBlank() || quoteId.trim().length() > 128
                || sourceWalletId == null || sourceWalletId.isBlank() || sourceWalletId.trim().length() > 128
                || targetParticipantId == null || targetParticipantId.isBlank() || targetParticipantId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "quoteId, sourceWalletId, and targetParticipantId are required (max 128 chars)");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (>= 8 chars) is required");
        }
        String normQuoteId = quoteId.trim();
        String normSource = sourceWalletId.trim();
        String normTargetParticipant = targetParticipantId.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normSource);
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_09_PVP:" + CbdcTraceparentSupport.sha256Hex(normSource + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "quoteId", normQuoteId,
                "sourceWalletId", normSource,
                "targetParticipantId", normTargetParticipant,
                "sanctionsHit", sanctionsHit
        ));

        try {
            return executeInTx(() -> {
                CbdcMbridgeFxQuote quote = mbridgeFxQuoteRepository.findByIdForUpdate(normQuoteId)
                        .orElseThrow(() -> new CbdcJourneyException(404, "fx_quote_not_found",
                                "mBridge FX quote not found: " + normQuoteId));
                CbdcLedgerWallet sourceWallet = requireWalletForUpdate(normSource);

                try {
                    if (!quote.getWalletId().equals(normSource)) {
                        throw new CbdcJourneyDeniedException(403, "wallet_ownership_violation",
                                "mBridge FX quote belongs to another wallet: " + quote.getWalletId());
                    }
                    sourceWallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_09, "DENIED", denied.getMessage(),
                            callerSubject, null, normSource, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }

                Optional<CbdcMbridgePvpSettlementResult> postLockSettlement = checkMbridgePvpReplay(
                        normSource, normIdem, normQuoteId, reqHash);
                if (postLockSettlement.isPresent()) {
                    return postLockSettlement.get();
                }
                Optional<CbdcMbridgePvpSettlementResult> postLockIdem = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcMbridgePvpSettlementResult.class);
                if (postLockIdem.isPresent()) {
                    return postLockIdem.get().asReplay();
                }

                try {
                    sourceWallet.assertActive();
                    assertTouristActiveIfPresent(normSource, now);
                    sourceWallet.assertCurrency(quote.getSourceCurrency());
                    quote.assertSettleable(now);

                    boolean screenHit = mbridgeCorridorGateway.screenParticipantSanctioned(normTargetParticipant, normTrace)
                            || sanctionsHit;
                    if (screenHit) {
                        sourceWallet.freeze("SANCTIONS_HIT_MBRIDGE:" + normTargetParticipant);
                        walletRepository.save(sourceWallet);
                        String freezeAuditId = recordAudit(
                                CbdcJourneyCode.CB_09,
                                "FROZEN",
                                sourceWallet.getFreezeReason(),
                                callerSubject,
                                null,
                                normSource,
                                normTrace,
                                now
                        );
                        Map<String, Object> freezeEvent = new LinkedHashMap<>();
                        freezeEvent.put("auditId", freezeAuditId);
                        freezeEvent.put("walletId", normSource);
                        freezeEvent.put("decision", "FREEZE");
                        freezeEvent.put("reason", sourceWallet.getFreezeReason());
                        freezeEvent.put("actorId", callerSubject);
                        freezeEvent.put("occurredAt", now.toString());
                        appendOutbox("cbdc.wallet.freeze.audited.v1",
                                "com.amanahfi.cbdc.wallet.freeze.audited.v1", normSource, normTrace, now, freezeEvent);
                        CbdcJourneyDeniedException denied = new CbdcJourneyDeniedException(
                                422,
                                "sanctions_hit_wallet_frozen",
                                "mBridge PvP blocked and wallet frozen due to sanctions hit: " + normTargetParticipant
                        );
                        saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                        throw denied;
                    }

                    CbdcTierLimitsProperties.TierLimit srcLimit = tierLimitsProperties.limitFor(sourceWallet.getTier());
                    LocalDate windowDate = LocalDate.ofInstant(now, ZoneOffset.UTC);
                    sourceWallet.debitForTransfer(
                            quote.getSourceAmountMinor(),
                            true,
                            srcLimit.getPerTxCapMinor(),
                            srcLimit.getDailyCapMinor(),
                            windowDate
                    );

                    CbdcMbridgeCorridorGateway.SettlementReceipt receipt = mbridgeCorridorGateway.settlePvp(
                            quote.getQuoteId(),
                            quote.getCorridor(),
                            quote.getSourceCurrency(),
                            quote.getTargetCurrency(),
                            quote.getSourceAmountMinor(),
                            quote.getTargetAmountMinor(),
                            normTargetParticipant,
                            normTrace
                    );
                    quote.markSettled(now);
                    walletRepository.save(sourceWallet);
                    mbridgeFxQuoteRepository.save(quote);

                    String settlementId = "pvp-" + UUID.randomUUID().toString().substring(0, 12);
                    String execId = "exec-pvp-" + UUID.randomUUID().toString().substring(0, 10);
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-pvp-" + UUID.randomUUID().toString().substring(0, 12),
                            execId,
                            CbdcLedgerEntry.EntryType.MBRIDGE_PVP_DEBIT,
                            sourceWallet.getWalletId(),
                            null,
                            quote.getSourceAmountMinor(),
                            quote.getSourceCurrency(),
                            sourceWallet.getBalanceMinor(),
                            normTrace,
                            now,
                            settlementId
                    ));

                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_09,
                            "APPROVED",
                            "Settled atomic mBridge PvP " + settlementId + " via " + quote.getCorridor()
                                    + " (" + quote.getSourceAmountMinor() + " " + quote.getSourceCurrency()
                                    + " -> " + quote.getTargetAmountMinor() + " " + quote.getTargetCurrency() + ")",
                            callerSubject,
                            null,
                            normSource,
                            normTrace,
                            now
                    );

                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", "CrossBorderSettled");
                    payload.put("journeyCode", "CB-09");
                    payload.put("executionId", execId);
                    payload.put("settlementId", settlementId);
                    payload.put("quoteId", quote.getQuoteId());
                    payload.put("sourceWalletId", normSource);
                    payload.put("targetParticipantId", normTargetParticipant);
                    payload.put("corridor", quote.getCorridor());
                    payload.put("sourceCurrency", quote.getSourceCurrency());
                    payload.put("targetCurrency", quote.getTargetCurrency());
                    payload.put("aedLegDebitedMinor", quote.getSourceAmountMinor().toString());
                    payload.put("fxRateBps", quote.getFxRateBps());
                    payload.put("targetAmountMinor", quote.getTargetAmountMinor().toString());
                    payload.put("mbridgeTxRef", receipt.mbridgeTxRef());
                    payload.put("dryRun", receipt.dryRun());
                    payload.put("status", "SETTLED");
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox("cbdc.crossborder.settled.v1",
                            "com.amanahfi.cbdc.crossborder.settled.v1", normSource, normTrace, now, payload);

                    CbdcMbridgePvpSettlementResult result = new CbdcMbridgePvpSettlementResult(
                            settlementId,
                            execId,
                            quote.getQuoteId(),
                            normSource,
                            normTargetParticipant,
                            quote.getCorridor(),
                            quote.getSourceCurrency(),
                            quote.getTargetCurrency(),
                            quote.getSourceAmountMinor(),
                            quote.getFxRateBps(),
                            quote.getTargetAmountMinor(),
                            sourceWallet.getBalanceMinor(),
                            receipt.mbridgeTxRef(),
                            receipt.dryRun(),
                            "SETTLED",
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    mbridgePvpSettlementRepository.save(new CbdcMbridgePvpSettlement(
                            settlementId,
                            execId,
                            quote.getQuoteId(),
                            normSource,
                            normTargetParticipant,
                            normIdem,
                            quote.getCorridor(),
                            quote.getSourceCurrency(),
                            quote.getTargetCurrency(),
                            quote.getSourceAmountMinor(),
                            quote.getFxRateBps(),
                            quote.getTargetAmountMinor(),
                            receipt.mbridgeTxRef(),
                            receipt.dryRun(),
                            "SETTLED",
                            auditId,
                            eventId,
                            normTrace,
                            reqHash,
                            toJson(result),
                            now
                    ));
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    if (!"sanctions_hit_wallet_frozen".equals(denied.code())) {
                        recordAudit(CbdcJourneyCode.CB_09, "DENIED", denied.getMessage(),
                                callerSubject, null, normSource, normTrace, now);
                        saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    }
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return recoverMbridgePvpConflict(callerSubject, scope, normIdem, normSource, normQuoteId, reqHash, now);
        }
    }

    private CbdcMbridgePvpSettlementResult recoverMbridgePvpConflict(
            String callerSubject,
            String scope,
            String normIdem,
            String normSource,
            String normQuoteId,
            String reqHash,
            Instant now
    ) {
        return executeInTx(() -> {
            CbdcLedgerWallet sourceWallet = requireWalletForUpdate(normSource);
            sourceWallet.assertOwnedBy(callerSubject);
            Optional<CbdcMbridgePvpSettlementResult> replay = checkMbridgePvpReplay(
                    normSource, normIdem, normQuoteId, reqHash);
            if (replay.isPresent()) {
                return replay.get();
            }
            Optional<CbdcMbridgePvpSettlementResult> idemReplay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcMbridgePvpSettlementResult.class);
            if (idemReplay.isPresent()) {
                return idemReplay.get().asReplay();
            }
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Concurrent mBridge PvP settlement or idempotency conflict for quoteId: " + normQuoteId);
        });
    }

    private Optional<CbdcMbridgePvpSettlementResult> checkMbridgePvpReplay(
            String sourceWalletId,
            String idempotencyKey,
            String quoteId,
            String reqHash
    ) {
        Optional<CbdcMbridgePvpSettlement> bySourceIdem =
                mbridgePvpSettlementRepository.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey);
        if (bySourceIdem.isPresent()) {
            CbdcMbridgePvpSettlement rec = bySourceIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different mBridge PvP payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcMbridgePvpSettlementResult.class).asReplay());
        }
        Optional<CbdcMbridgePvpSettlement> byQuote = mbridgePvpSettlementRepository.findByQuoteId(quoteId);
        if (byQuote.isPresent()) {
            throw new CbdcJourneyException(409, "fx_quote_already_settled",
                    "mBridge FX quote already settled: " + quoteId);
        }
        return Optional.empty();
    }

    public CbdcTokenisedDepositConversionResult convertTokenisedDeposit(
            String callerSubject,
            String walletId,
            String issuerBankCode,
            CbdcTokenisedDepositDirection direction,
            String currency,
            BigInteger amountMinor,
            String idempotencyKey,
            String traceparent
    ) {
        if (walletId == null || walletId.isBlank() || walletId.trim().length() > 128
                || issuerBankCode == null || issuerBankCode.isBlank() || issuerBankCode.trim().length() > 64
                || direction == null
                || currency == null || currency.isBlank()
                || amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "walletId, issuerBankCode, direction, currency, and positive amountMinor are required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        String normWallet = walletId.trim();
        String normIssuer = issuerBankCode.trim().toUpperCase();
        String normCurr = currency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        fundRateLimiter.checkAndConsume(callerSubject, normWallet);
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_10_TOK:" + CbdcTraceparentSupport.sha256Hex(normWallet + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "walletId", normWallet,
                "issuerBankCode", normIssuer,
                "direction", direction.name(),
                "currency", normCurr,
                "amountMinor", amountMinor.toString()
        ));

        try {
            return executeInTx(() -> {
                CbdcLedgerWallet wallet = requireWalletForUpdate(normWallet);
                try {
                    wallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_10, "DENIED", denied.getMessage(),
                            callerSubject, null, normWallet, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
                CbdcDepositAccount linkedDeposit = (direction == CbdcTokenisedDepositDirection.REDEEM_TO_CBDC
                        && wallet.hasLinkedDepositAccount())
                        ? depositAccountRepository.findByIdForUpdate(wallet.getLinkedDepositAccountId())
                        .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                                "Linked deposit account not found: " + wallet.getLinkedDepositAccountId()))
                        : null;
                Optional<CbdcTokenisedDepositAccount> lockedAccount = tokenisedDepositAccountRepository
                        .findByWalletIssuerCurrencyForUpdate(normWallet, normIssuer, normCurr);

                Optional<CbdcTokenisedDepositConversionResult> postReplay = checkTokenisedDepositReplay(
                        normWallet, normIdem, reqHash);
                if (postReplay.isPresent()) {
                    return postReplay.get();
                }
                Optional<CbdcTokenisedDepositConversionResult> postIdem = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcTokenisedDepositConversionResult.class);
                if (postIdem.isPresent()) {
                    return postIdem.get().asReplay();
                }

                try {
                    wallet.assertActive();
                    assertTouristActiveIfPresent(normWallet, now);
                    wallet.assertCurrency(normCurr);
                    if (linkedDeposit != null) {
                        linkedDeposit.assertCurrency(normCurr);
                    }

                    CbdcTierLimitsProperties.TierLimit limit = tierLimitsProperties.limitFor(wallet.getTier());
                    CbdcTokenisedDepositAccount tokenAccount = lockedAccount.orElse(null);
                    BigInteger sweptMinor = BigInteger.ZERO;
                    String conversionId = "tokc-" + UUID.randomUUID().toString().substring(0, 12);
                    String execId = "exec-tok-" + UUID.randomUUID().toString().substring(0, 10);

                    if (direction == CbdcTokenisedDepositDirection.MINT_TOKENISED_DEPOSIT) {
                        LocalDate windowDate = LocalDate.ofInstant(now, ZoneOffset.UTC);
                        wallet.debitForTransfer(
                                amountMinor,
                                true,
                                limit.getPerTxCapMinor(),
                                limit.getDailyCapMinor(),
                                windowDate
                        );
                        if (tokenAccount == null) {
                            tokenAccount = CbdcTokenisedDepositAccount.open(
                                    "toka-" + UUID.randomUUID().toString().substring(0, 12),
                                    normWallet,
                                    normIssuer,
                                    normCurr,
                                    now
                            );
                        }
                        tokenAccount.mint(amountMinor, now);
                        walletRepository.save(wallet);
                        tokenAccount = tokenisedDepositAccountRepository.save(tokenAccount);
                        ledgerEntryRepository.save(new CbdcLedgerEntry(
                                "ent-tokm-" + UUID.randomUUID().toString().substring(0, 11),
                                execId,
                                CbdcLedgerEntry.EntryType.TOK_DEP_MINT_DEBIT,
                                normWallet,
                                null,
                                amountMinor,
                                normCurr,
                                wallet.getBalanceMinor(),
                                normTrace,
                                now,
                                conversionId
                        ));
                    } else {
                        if (tokenAccount == null) {
                            throw new CbdcJourneyDeniedException(422, "insufficient_tokenised_deposit_balance",
                                    "No tokenised deposit account found for issuer " + normIssuer);
                        }
                        tokenAccount.redeem(amountMinor, now);
                        sweptMinor = wallet.receiveIncomingWithSweep(amountMinor, limit.getMaxHoldingMinor());
                        BigInteger creditedMinor = amountMinor.subtract(sweptMinor);
                        walletRepository.save(wallet);
                        tokenAccount = tokenisedDepositAccountRepository.save(tokenAccount);
                        if (creditedMinor.compareTo(BigInteger.ZERO) > 0) {
                            ledgerEntryRepository.save(new CbdcLedgerEntry(
                                    "ent-tokr-" + UUID.randomUUID().toString().substring(0, 11),
                                    execId,
                                    CbdcLedgerEntry.EntryType.TOK_DEP_REDEEM_CREDIT,
                                    normWallet,
                                    null,
                                    creditedMinor,
                                    normCurr,
                                    wallet.getBalanceMinor(),
                                    normTrace,
                                    now,
                                    conversionId
                            ));
                        }
                        if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                            linkedDeposit.credit(sweptMinor);
                            depositAccountRepository.save(linkedDeposit);
                            ledgerEntryRepository.save(new CbdcLedgerEntry(
                                    "ent-toks-" + UUID.randomUUID().toString().substring(0, 11),
                                    execId,
                                    CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                                    normWallet,
                                    linkedDeposit.getDepositAccountId(),
                                    sweptMinor,
                                    normCurr,
                                    linkedDeposit.getBalanceMinor(),
                                    normTrace,
                                    now,
                                    conversionId
                            ));
                        }
                    }

                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_10,
                            "APPROVED",
                            "Converted CBDC <-> tokenised deposit (" + direction + ") " + amountMinor + " " + normCurr
                                    + " at issuer " + normIssuer,
                            callerSubject,
                            null,
                            normWallet,
                            normTrace,
                            now
                    );

                    boolean mint = direction == CbdcTokenisedDepositDirection.MINT_TOKENISED_DEPOSIT;
                    String topic = mint ? "cbdc.tokenised.deposit.minted.v1" : "cbdc.tokenised.deposit.redeemed.v1";
                    String ceType = mint ? "com.amanahfi.cbdc.tokenised.deposit.minted.v1"
                            : "com.amanahfi.cbdc.tokenised.deposit.redeemed.v1";
                    String eventName = mint ? "TokenisedDepositMinted" : "TokenisedDepositRedeemed";

                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", eventName);
                    payload.put("journeyCode", "CB-10");
                    payload.put("executionId", execId);
                    payload.put("conversionId", conversionId);
                    payload.put("tokenAccountId", tokenAccount.getTokenAccountId());
                    payload.put("walletId", normWallet);
                    payload.put("issuerBankCode", normIssuer);
                    payload.put("direction", direction.name());
                    payload.put("currency", normCurr);
                    payload.put("amountMinor", amountMinor.toString());
                    payload.put("sweptToDepositMinor", sweptMinor.toString());
                    payload.put("cbdcBalanceAfterMinor", wallet.getBalanceMinor().toString());
                    payload.put("tokenisedBalanceAfterMinor", tokenAccount.getTokenisedBalanceMinor().toString());
                    payload.put("status", "COMPLETED");
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox(topic, ceType, normWallet, normTrace, now, payload);

                    CbdcTokenisedDepositConversionResult result = new CbdcTokenisedDepositConversionResult(
                            conversionId,
                            execId,
                            tokenAccount.getTokenAccountId(),
                            normWallet,
                            normIssuer,
                            direction,
                            normCurr,
                            amountMinor,
                            sweptMinor,
                            wallet.getBalanceMinor(),
                            tokenAccount.getTokenisedBalanceMinor(),
                            "COMPLETED",
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    tokenisedDepositTransferRepository.save(new CbdcTokenisedDepositTransfer(
                            conversionId,
                            execId,
                            tokenAccount.getTokenAccountId(),
                            normWallet,
                            normIssuer,
                            direction,
                            normIdem,
                            normCurr,
                            amountMinor,
                            sweptMinor,
                            auditId,
                            eventId,
                            normTrace,
                            reqHash,
                            toJson(result),
                            now
                    ));
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_10, "DENIED", denied.getMessage(),
                            callerSubject, null, normWallet, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                CbdcLedgerWallet wallet = requireWalletForUpdate(normWallet);
                wallet.assertOwnedBy(callerSubject);
                Optional<CbdcTokenisedDepositConversionResult> replay = checkTokenisedDepositReplay(
                        normWallet, normIdem, reqHash);
                if (replay.isPresent()) {
                    return replay.get();
                }
                return checkIdempotency(scope, normIdem, reqHash, now, CbdcTokenisedDepositConversionResult.class)
                        .map(CbdcTokenisedDepositConversionResult::asReplay)
                        .orElseThrow(() -> new CbdcJourneyException(409, "idempotency_conflict",
                                "Concurrent tokenised deposit conversion conflict"));
            });
        }
    }

    private Optional<CbdcTokenisedDepositConversionResult> checkTokenisedDepositReplay(
            String walletId,
            String idempotencyKey,
            String reqHash
    ) {
        Optional<CbdcTokenisedDepositTransfer> existing =
                tokenisedDepositTransferRepository.findByWalletIdAndIdempotencyKey(walletId, idempotencyKey);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        CbdcTokenisedDepositTransfer rec = existing.get();
        if (!rec.reqHash().equals(reqHash)) {
            throw new CbdcJourneyException(409, "idempotency_conflict",
                    "Idempotency-Key already processed with different tokenised deposit payload");
        }
        return Optional.of(fromJson(rec.responseJson(), CbdcTokenisedDepositConversionResult.class).asReplay());
    }

    public CbdcTokenisedAssetDvpResult settleTokenisedAssetDvp(
            String callerSubject,
            String dvpOrderId,
            String buyerWalletId,
            String sellerWalletId,
            String assetRegistryId,
            String assetId,
            BigInteger assetQuantityUnits,
            BigInteger cashAmountMinor,
            String currency,
            boolean simulateDeliveryFailure,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        if (buyerWalletId == null || buyerWalletId.isBlank() || buyerWalletId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "dvpOrderId, buyerWalletId, sellerWalletId, assetRegistryId, assetId, and currency are required");
        }
        String normIdem = idempotencyKey.trim();
        String normBuyer = buyerWalletId.trim();
        String normOrderId = (dvpOrderId == null || dvpOrderId.isBlank())
                ? "dvp-" + CbdcTraceparentSupport.sha256Hex(normBuyer + ":" + normIdem).substring(0, 16)
                : CbdcTransferIdPolicy.normalize(dvpOrderId);
        CbdcTokenisedAssetDvp.validateOrderInputs(
                normOrderId, buyerWalletId, sellerWalletId, assetRegistryId, assetId,
                assetQuantityUnits, cashAmountMinor, currency
        );
        String normSeller = sellerWalletId.trim();
        String normRegistry = assetRegistryId.trim().toUpperCase();
        String normAsset = assetId.trim();
        String normCurr = currency.trim().toUpperCase();
        fundRateLimiter.checkAndConsume(callerSubject, normBuyer);
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_11_DVP:" + CbdcTraceparentSupport.sha256Hex(normBuyer + ":" + callerSubject).substring(0, 32);
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("dvpOrderId", normOrderId);
        canonical.put("buyerWalletId", normBuyer);
        canonical.put("sellerWalletId", normSeller);
        canonical.put("assetRegistryId", normRegistry);
        canonical.put("assetId", normAsset);
        canonical.put("assetQuantityUnits", assetQuantityUnits.toString());
        canonical.put("cashAmountMinor", cashAmountMinor.toString());
        canonical.put("currency", normCurr);
        canonical.put("simulateDeliveryFailure", simulateDeliveryFailure);
        String reqHash = canonicalHash(canonical);

        try {
            return executeInTx(() -> {
                LockedWallets locked = lockDistinctWallets(normBuyer, normSeller);
                CbdcLedgerWallet buyerWallet = locked.source();
                CbdcLedgerWallet sellerWallet = locked.target();
                CbdcDepositAccount sellerDeposit = locked.targetDeposit();

                try {
                    buyerWallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_11, "DENIED", denied.getMessage(),
                            callerSubject, null, normBuyer, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }

                Optional<CbdcTokenisedAssetDvpResult> postReplay = checkTokenisedAssetDvpReplay(
                        normBuyer, normIdem, normOrderId, reqHash);
                if (postReplay.isPresent()) {
                    return postReplay.get();
                }
                Optional<CbdcTokenisedAssetDvpResult> postIdem = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcTokenisedAssetDvpResult.class);
                if (postIdem.isPresent()) {
                    return postIdem.get().asReplay();
                }

                try {
                    buyerWallet.assertActive();
                    sellerWallet.assertActive();
                    assertTouristActiveForPairIfPresent(normBuyer, normSeller, now);
                    buyerWallet.assertCurrency(normCurr);
                    sellerWallet.assertCurrency(normCurr);
                    if (sellerDeposit != null) {
                        sellerDeposit.assertCurrency(normCurr);
                    }

                    CbdcTierLimitsProperties.TierLimit buyerLimit = tierLimitsProperties.limitFor(buyerWallet.getTier());
                    CbdcTierLimitsProperties.TierLimit sellerLimit = tierLimitsProperties.limitFor(sellerWallet.getTier());
                    LocalDate windowDate = LocalDate.ofInstant(now, ZoneOffset.UTC);

                    // Pre-validate buyer liquidity/tier caps and seller holding/sweep limits before custody delivery
                    buyerWallet.assertCanDebitForTransfer(
                            cashAmountMinor,
                            true,
                            buyerLimit.getPerTxCapMinor(),
                            buyerLimit.getDailyCapMinor(),
                            windowDate
                    );
                    sellerWallet.assertCanReceiveIncomingWithSweep(
                            cashAmountMinor, sellerLimit.getMaxHoldingMinor());

                    CbdcEnsembleCustodyGateway.DeliveryReceipt receipt = ensembleCustodyGateway.executeAtomicAssetDelivery(
                            normOrderId,
                            normBuyer,
                            normSeller,
                            normRegistry,
                            normAsset,
                            assetQuantityUnits,
                            cashAmountMinor,
                            normCurr,
                            simulateDeliveryFailure,
                            normTrace
                    );

                    buyerWallet.debitForTransfer(
                            cashAmountMinor,
                            true,
                            buyerLimit.getPerTxCapMinor(),
                            buyerLimit.getDailyCapMinor(),
                            windowDate
                    );
                    BigInteger sweptMinor = sellerWallet.receiveIncomingWithSweep(
                            cashAmountMinor, sellerLimit.getMaxHoldingMinor());
                    BigInteger sellerCredited = cashAmountMinor.subtract(sweptMinor);

                    walletRepository.save(buyerWallet);
                    walletRepository.save(sellerWallet);

                    String execId = "exec-dvp-" + UUID.randomUUID().toString().substring(0, 10);
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-dvpd-" + UUID.randomUUID().toString().substring(0, 11),
                            execId,
                            CbdcLedgerEntry.EntryType.DVP_CASH_DEBIT,
                            normBuyer,
                            null,
                            cashAmountMinor,
                            normCurr,
                            buyerWallet.getBalanceMinor(),
                            normTrace,
                            now,
                            normOrderId
                    ));
                    if (sellerCredited.compareTo(BigInteger.ZERO) > 0) {
                        ledgerEntryRepository.save(new CbdcLedgerEntry(
                                "ent-dvpc-" + UUID.randomUUID().toString().substring(0, 11),
                                execId,
                                CbdcLedgerEntry.EntryType.DVP_CASH_CREDIT,
                                normSeller,
                                null,
                                sellerCredited,
                                normCurr,
                                sellerWallet.getBalanceMinor(),
                                normTrace,
                                now,
                                normOrderId
                        ));
                    }
                    if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && sellerDeposit != null) {
                        sellerDeposit.credit(sweptMinor);
                        depositAccountRepository.save(sellerDeposit);
                        ledgerEntryRepository.save(new CbdcLedgerEntry(
                                "ent-dvps-" + UUID.randomUUID().toString().substring(0, 11),
                                execId,
                                CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                                normSeller,
                                sellerDeposit.getDepositAccountId(),
                                sweptMinor,
                                normCurr,
                                sellerDeposit.getBalanceMinor(),
                                normTrace,
                                now,
                                normOrderId
                        ));
                    }

                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_11,
                            "APPROVED",
                            "Settled atomic DvP " + normOrderId + " for " + assetQuantityUnits + " units of " + normAsset
                                    + " (" + cashAmountMinor + " " + normCurr + ")",
                            callerSubject,
                            null,
                            normBuyer,
                            normTrace,
                            now
                    );

                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", "DvPSettled");
                    payload.put("journeyCode", "CB-11");
                    payload.put("executionId", execId);
                    payload.put("dvpOrderId", normOrderId);
                    payload.put("buyerWalletId", normBuyer);
                    payload.put("sellerWalletId", normSeller);
                    payload.put("assetRegistryId", normRegistry);
                    payload.put("assetId", normAsset);
                    payload.put("assetQuantityUnits", assetQuantityUnits.toString());
                    payload.put("cashAmountMinor", cashAmountMinor.toString());
                    payload.put("sweptToDepositMinor", sweptMinor.toString());
                    payload.put("currency", normCurr);
                    payload.put("custodyTxRef", receipt.custodyTxRef());
                    payload.put("dryRun", receipt.dryRun());
                    payload.put("status", "SETTLED");
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox("cbdc.dvp.settled.v1",
                            "com.amanahfi.cbdc.dvp.settled.v1", normBuyer, normTrace, now, payload);

                    CbdcTokenisedAssetDvpResult result = new CbdcTokenisedAssetDvpResult(
                            normOrderId,
                            execId,
                            normBuyer,
                            normSeller,
                            normRegistry,
                            normAsset,
                            assetQuantityUnits,
                            cashAmountMinor,
                            sweptMinor,
                            buyerWallet.getBalanceMinor(),
                            sellerWallet.getBalanceMinor(),
                            normCurr,
                            receipt.custodyTxRef(),
                            receipt.dryRun(),
                            "SETTLED",
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    tokenisedAssetDvpRepository.save(new CbdcTokenisedAssetDvp(
                            normOrderId,
                            execId,
                            normBuyer,
                            normSeller,
                            normIdem,
                            normRegistry,
                            normAsset,
                            assetQuantityUnits,
                            cashAmountMinor,
                            sweptMinor,
                            normCurr,
                            receipt.custodyTxRef(),
                            receipt.dryRun(),
                            "SETTLED",
                            auditId,
                            eventId,
                            normTrace,
                            reqHash,
                            toJson(result),
                            now
                    ));
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_11, "DENIED", denied.getMessage(),
                            callerSubject, null, normBuyer, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                CbdcLedgerWallet buyerWallet = requireWalletForUpdate(normBuyer);
                buyerWallet.assertOwnedBy(callerSubject);
                Optional<CbdcTokenisedAssetDvpResult> replay = checkTokenisedAssetDvpReplay(
                        normBuyer, normIdem, normOrderId, reqHash);
                if (replay.isPresent()) {
                    return replay.get();
                }
                return checkIdempotency(scope, normIdem, reqHash, now, CbdcTokenisedAssetDvpResult.class)
                        .map(CbdcTokenisedAssetDvpResult::asReplay)
                        .orElseThrow(() -> new CbdcJourneyException(409, "idempotency_conflict",
                                "Concurrent atomic DvP settlement conflict for orderId: " + normOrderId));
            });
        }
    }

    private Optional<CbdcTokenisedAssetDvpResult> checkTokenisedAssetDvpReplay(
            String buyerWalletId,
            String idempotencyKey,
            String dvpOrderId,
            String reqHash
    ) {
        Optional<CbdcTokenisedAssetDvp> byBuyerIdem =
                tokenisedAssetDvpRepository.findByBuyerWalletIdAndIdempotencyKey(buyerWalletId, idempotencyKey);
        if (byBuyerIdem.isPresent()) {
            CbdcTokenisedAssetDvp rec = byBuyerIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different DvP payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcTokenisedAssetDvpResult.class).asReplay());
        }
        Optional<CbdcTokenisedAssetDvp> byOrder = tokenisedAssetDvpRepository.findByDvpOrderId(dvpOrderId);
        if (byOrder.isPresent()) {
            throw new CbdcJourneyException(409, "dvp_order_already_settled",
                    "Tokenised asset DvP order already settled: " + dvpOrderId);
        }
        return Optional.empty();
    }

    private Optional<CbdcG2pDisbursement.Result> checkG2pReplay(
            String sourceWalletId,
            String idempotencyKey,
            String batchId,
            String reqHash
    ) {
        Optional<CbdcG2pDisbursement> byId = g2pDisbursementRepository.findByBatchId(batchId);
        if (byId.isPresent()) {
            CbdcG2pDisbursement rec = byId.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "batchId already processed with different payload: " + batchId);
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcG2pDisbursement.Result.class).asReplay());
        }
        Optional<CbdcG2pDisbursement> bySourceIdem =
                g2pDisbursementRepository.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey);
        if (bySourceIdem.isPresent()) {
            CbdcG2pDisbursement rec = bySourceIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different G2P payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcG2pDisbursement.Result.class).asReplay());
        }
        return Optional.empty();
    }

    private record LockedWallets(
            CbdcLedgerWallet source,
            CbdcLedgerWallet target,
            CbdcDepositAccount targetDeposit
    ) {
    }

    private LockedWallets lockDistinctWallets(String sourceWalletId, String targetWalletId) {
        String firstId = sourceWalletId.compareTo(targetWalletId) < 0 ? sourceWalletId : targetWalletId;
        String secondId = sourceWalletId.compareTo(targetWalletId) < 0 ? targetWalletId : sourceWalletId;
        CbdcLedgerWallet firstWallet = requireWalletForUpdate(firstId);
        CbdcLedgerWallet secondWallet = requireWalletForUpdate(secondId);
        CbdcLedgerWallet sourceWallet = firstId.equals(sourceWalletId) ? firstWallet : secondWallet;
        CbdcLedgerWallet targetWallet = firstId.equals(sourceWalletId) ? secondWallet : firstWallet;
        CbdcDepositAccount linkedDeposit = targetWallet.hasLinkedDepositAccount()
                ? depositAccountRepository.findByIdForUpdate(targetWallet.getLinkedDepositAccountId())
                .orElseThrow(() -> new CbdcJourneyException(404, "deposit_not_found",
                        "Linked deposit account not found: " + targetWallet.getLinkedDepositAccountId()))
                : null;
        return new LockedWallets(sourceWallet, targetWallet, linkedDeposit);
    }

    private String canonicalHash(Map<String, Object> canonical) {
        return CbdcTraceparentSupport.sha256Hex(toJson(new TreeMap<>(canonical)));
    }

    public CbdcTouristWalletResult openTouristWallet(
            String callerSubject,
            String walletId,
            String lfiCode,
            String passportCountry,
            String passportNumber,
            String linkedDepositAccountId,
            String currency,
            Instant exitExpiresAt,
            String verifiedJwtKycStatus,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String normIdem = idempotencyKey.trim();
        CbdcTouristWallet validated = CbdcTouristWallet.onboard(
                walletId, callerSubject, lfiCode, passportCountry, passportNumber, currency,
                linkedDepositAccountId, exitExpiresAt, "aud-pending", "evt-pending", normTrace, now
        );
        String normWallet = validated.getWalletId();
        String normCurr = validated.getCurrency();
        String normDeposit = validated.getLinkedDepositId();
        Optional<CbdcKycRecord> trustedKycRecord = kycRecordRepository.findBySubject(callerSubject);
        String effectiveKyc = resolveTrustedKycStatus(callerSubject, verifiedJwtKycStatus);
        String scope = "CB_13_TOURIST_OPEN:" + CbdcTraceparentSupport.sha256Hex(normWallet + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "walletId", normWallet,
                "lfiCode", validated.getLfiCode(),
                "passportCountry", validated.getPassportCountry(),
                "passportHash", validated.getPassportHash(),
                "linkedDepositAccountId", normDeposit == null ? "" : normDeposit,
                "currency", normCurr,
                "exitExpiresAt", validated.getExitExpiresAt().toString(),
                "kycStatus", effectiveKyc
        ));
        try {
            return executeInTx(() -> {
                Optional<CbdcLedgerWallet> existing = walletRepository.findByIdForUpdate(normWallet);
                if (existing.isPresent()) {
                    existing.get().assertOwnedBy(callerSubject);
                    Optional<CbdcTouristWalletResult> replay = checkIdempotency(
                            scope, normIdem, reqHash, now, CbdcTouristWalletResult.class);
                    if (replay.isPresent()) {
                        return replay.get().asReplay();
                    }
                    throw new CbdcJourneyException(409, "wallet_already_exists",
                            "Digital Dirham wallet already exists: " + normWallet);
                }
                Optional<CbdcTouristWalletResult> replay = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcTouristWalletResult.class);
                if (replay.isPresent()) {
                    return replay.get().asReplay();
                }
                try {
                    if (trustedKycRecord.isEmpty() || trustedKycRecord.get().getStatus() != CbdcKycRecord.Status.PASSED) {
                        throw new CbdcJourneyDeniedException(422, "kyc_verification_failed",
                                "Passport KYC verification failed or missing trusted KYC record (status="
                                        + effectiveKyc + ") for tourist wallet " + normWallet);
                    }
                    if (!trustedKycRecord.get().matchesPassport(
                            validated.getPassportCountry(), validated.getPassportHash())) {
                        throw new CbdcJourneyDeniedException(422, "kyc_passport_mismatch",
                                "Trusted KYC record is not bound to the submitted passport for tourist wallet " + normWallet);
                    }
                    if (normDeposit != null) {
                        depositAccountRepository.findById(normDeposit)
                                .ifPresent(dep -> dep.assertCurrency(normCurr));
                    }
                    var tierLimit = tierLimitsProperties.limitFor(CbdcWalletTier.TIER_1);
                    CbdcLedgerWallet savedWallet = walletRepository.save(CbdcLedgerWallet.openOwnedAtLfi(
                            CbdcWalletOwner.of(callerSubject),
                            normWallet,
                            validated.getLfiCode(),
                            normDeposit,
                            CbdcWalletTier.TIER_1,
                            normCurr,
                            tierLimit.getOfflineCapMinor()
                    ));
                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_13,
                            "APPROVED",
                            "Opened non-resident tourist wallet " + normWallet + " (country="
                                    + validated.getPassportCountry() + ")",
                            callerSubject,
                            null,
                            normWallet,
                            normTrace,
                            now
                    );
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", "TouristWalletCreated");
                    payload.put("journeyCode", "CB-13");
                    payload.put("walletId", normWallet);
                    payload.put("lfiCode", validated.getLfiCode());
                    payload.put("passportCountry", validated.getPassportCountry());
                    payload.put("passportHash", validated.getPassportHash());
                    payload.put("tier", CbdcWalletTier.TIER_1.name());
                    payload.put("exitExpiresAt", validated.getExitExpiresAt().toString());
                    payload.put("currency", normCurr);
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox(
                            "cbdc.wallet.tourist.created.v1",
                            "com.amanahfi.cbdc.wallet.tourist.created.v1",
                            normWallet,
                            normTrace,
                            now,
                            payload
                    );
                    CbdcTouristWallet persisted = touristWalletRepository.save(new CbdcTouristWallet(
                            normWallet,
                            callerSubject,
                            validated.getLfiCode(),
                            validated.getPassportCountry(),
                            validated.getPassportHash(),
                            CbdcWalletTier.TIER_1,
                            normCurr,
                            normDeposit,
                            validated.getExitExpiresAt(),
                            CbdcTouristWallet.Status.ACTIVE,
                            BigInteger.ZERO,
                            null,
                            null,
                            auditId,
                            eventId,
                            normTrace,
                            now,
                            now,
                            null
                    ));
                    CbdcTouristWalletResult result = new CbdcTouristWalletResult(
                            normWallet,
                            callerSubject,
                            persisted.getLfiCode(),
                            persisted.getPassportCountry(),
                            persisted.getPassportHash(),
                            persisted.getTier(),
                            "NON_RESIDENT_TOURIST",
                            persisted.getStatus(),
                            savedWallet.getBalanceMinor(),
                            normCurr,
                            tierLimit.getMaxHoldingMinor(),
                            tierLimit.getDailyCapMinor(),
                            persisted.getExitExpiresAt(),
                            persisted.getDefundedMinor(),
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_13, "DENIED", denied.getMessage(),
                            callerSubject, null, normWallet, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                walletRepository.findByIdForUpdate(normWallet)
                        .ifPresent(w -> w.assertOwnedBy(callerSubject));
                return checkIdempotency(scope, normIdem, reqHash, now, CbdcTouristWalletResult.class)
                        .map(CbdcTouristWalletResult::asReplay)
                        .orElseThrow(() -> new CbdcJourneyException(409, "wallet_already_exists",
                                "Digital Dirham tourist wallet already exists: " + normWallet));
            });
        }
    }

    public CbdcTouristExitDefundResult defundTouristWalletOnExit(
            String callerSubject,
            String walletId,
            String exitBorderPort,
            String redemptionAccountRef,
            String idempotencyKey,
            String traceparent
    ) {
        if (walletId == null || walletId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "walletId is required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        String normWallet = walletId.trim();
        String normPort = exitBorderPort == null || exitBorderPort.isBlank() ? "UAE-BORDER-EXIT" : exitBorderPort.trim();
        String normRedemption = redemptionAccountRef == null || redemptionAccountRef.isBlank() ? "" : redemptionAccountRef.trim();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_13_TOURIST_EXIT:" + CbdcTraceparentSupport.sha256Hex(normWallet + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "walletId", normWallet,
                "exitBorderPort", normPort,
                "redemptionAccountRef", normRedemption
        ));
        return executeInTx(() -> {
            CbdcLedgerWallet wallet = requireWalletForUpdate(normWallet);
            wallet.assertOwnedBy(callerSubject);
            CbdcTouristWallet tourist = touristWalletRepository.findByWalletIdForUpdate(normWallet)
                    .orElseThrow(() -> new CbdcJourneyException(404, "tourist_wallet_not_found",
                            "Tourist wallet not found: " + normWallet));
            Optional<CbdcTouristExitDefundResult> replay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcTouristExitDefundResult.class);
            if (replay.isPresent()) {
                return replay.get().asReplay();
            }
            try {
                if (tourist.getStatus() == CbdcTouristWallet.Status.EXITED) {
                    throw new CbdcJourneyDeniedException(422, "tourist_wallet_exited",
                            "Tourist wallet has already exited and been defunded: " + normWallet);
                }
                if (wallet.getOfflineBalanceMinor().compareTo(BigInteger.ZERO) > 0) {
                    throw new CbdcJourneyDeniedException(422, "tourist_offline_balance_outstanding",
                            "Reconcile or clear offline balance before exit defunding: " + normWallet);
                }
                String targetDepositId = !normRedemption.isEmpty()
                        ? normRedemption
                        : (wallet.hasLinkedDepositAccount() ? wallet.getLinkedDepositAccountId() : null);
                CbdcDepositAccount deposit = targetDepositId == null
                        ? null
                        : depositAccountRepository.findByIdForUpdate(targetDepositId).orElse(null);
                if (deposit != null) {
                    deposit.assertCurrency(wallet.getCurrency());
                }
                BigInteger defundedMinor = wallet.defundAllOnExit();
                BigInteger finalDefunded = tourist.markExited(
                        defundedMinor,
                        normPort,
                        deposit != null ? deposit.getDepositAccountId() : normRedemption,
                        now
                );
                walletRepository.save(wallet);
                touristWalletRepository.save(tourist);

                String execId = "exec-tex-" + UUID.randomUUID().toString().substring(0, 10);
                if (finalDefunded.compareTo(BigInteger.ZERO) > 0) {
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-tex-" + UUID.randomUUID().toString().substring(0, 12),
                            execId,
                            CbdcLedgerEntry.EntryType.TOURIST_EXIT_DEFUND_DEBIT,
                            normWallet,
                            deposit != null ? deposit.getDepositAccountId() : null,
                            finalDefunded,
                            wallet.getCurrency(),
                            wallet.getBalanceMinor(),
                            normTrace,
                            now,
                            execId
                    ));
                    if (deposit != null) {
                        deposit.credit(finalDefunded);
                        depositAccountRepository.save(deposit);
                        ledgerEntryRepository.save(new CbdcLedgerEntry(
                                "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                                execId,
                                CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                                normWallet,
                                deposit.getDepositAccountId(),
                                finalDefunded,
                                wallet.getCurrency(),
                                deposit.getBalanceMinor(),
                                normTrace,
                                now,
                                execId
                        ));
                    }
                }
                String auditId = recordAudit(
                        CbdcJourneyCode.CB_13,
                        "APPROVED",
                        "Defunded tourist wallet " + normWallet + " on exit amount=" + finalDefunded
                                + " port=" + tourist.getExitBorderPort(),
                        callerSubject,
                        null,
                        normWallet,
                        normTrace,
                        now
                );
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("eventName", "TouristWalletDefunded");
                payload.put("journeyCode", "CB-13");
                payload.put("walletId", normWallet);
                payload.put("defundedMinor", finalDefunded.toString());
                payload.put("currency", wallet.getCurrency());
                payload.put("redemptionAccountRef", tourist.getRedemptionAccountRef());
                payload.put("status", "EXITED");
                payload.put("occurredAt", now.toString());
                String eventId = appendOutbox(
                        "cbdc.wallet.tourist.defunded.v1",
                        "com.amanahfi.cbdc.wallet.tourist.defunded.v1",
                        normWallet,
                        normTrace,
                        now,
                        payload
                );
                CbdcTouristExitDefundResult result = new CbdcTouristExitDefundResult(
                        normWallet,
                        "EXITED",
                        finalDefunded,
                        wallet.getBalanceMinor(),
                        wallet.getCurrency(),
                        tourist.getRedemptionAccountRef(),
                        auditId,
                        eventId,
                        normTrace,
                        false,
                        now
                );
                saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                return result;
            } catch (CbdcJourneyDeniedException denied) {
                recordAudit(CbdcJourneyCode.CB_13, "DENIED", denied.getMessage(),
                        callerSubject, null, normWallet, normTrace, now);
                saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                throw denied;
            }
        });
    }

    public CbdcPrivacyPaymentResult settlePseudonymousPayment(
            String callerSubject,
            String transferId,
            String sourceWalletId,
            String targetWalletId,
            BigInteger amountMinor,
            String currency,
            String idempotencyKey,
            String traceparent
    ) {
        if (transferId == null || transferId.isBlank()
                || sourceWalletId == null || sourceWalletId.isBlank()
                || targetWalletId == null || targetWalletId.isBlank()
                || currency == null || currency.isBlank()
                || amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "transferId, sourceWalletId, targetWalletId, positive amountMinor, and currency are required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        String normTxId = CbdcTransferIdPolicy.normalize(transferId);
        String normSource = sourceWalletId.trim();
        String normTarget = targetWalletId.trim();
        String normCurr = currency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        if (normSource.equals(normTarget)) {
            throw new CbdcJourneyDeniedException(422, "self_transfer_not_allowed",
                    "Source and target wallets must differ: " + normSource);
        }
        fundRateLimiter.checkAndConsume(callerSubject, normSource);

        String scope = "CB_14_PRIV:" + CbdcTraceparentSupport.sha256Hex(normSource + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "transferId", normTxId,
                "sourceWalletId", normSource,
                "targetWalletId", normTarget,
                "amountMinor", amountMinor.toString(),
                "currency", normCurr
        ));
        try {
            return executeInTx(() -> {
                LockedWallets locked = lockDistinctWallets(normSource, normTarget);
                CbdcLedgerWallet sourceWallet = locked.source();
                CbdcLedgerWallet targetWallet = locked.target();
                CbdcDepositAccount linkedDeposit = locked.targetDeposit();
                try {
                    sourceWallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordMaskedPrivacyDenialAudit(normTxId, normSource, denied, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
                Optional<CbdcPrivacyPaymentResult> replay = checkPrivacyPaymentReplay(
                        normSource, normIdem, normTxId, reqHash);
                if (replay.isPresent()) {
                    return replay.get();
                }
                Optional<CbdcPrivacyPaymentResult> idemReplay = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcPrivacyPaymentResult.class);
                if (idemReplay.isPresent()) {
                    return idemReplay.get().asReplay();
                }
                try {
                    assertTouristActiveIfPresent(normSource, now);
                    assertTouristActiveIfPresent(normTarget, now);
                    sourceWallet.assertActiveForP2p("source");
                    targetWallet.assertActiveForP2p("target");
                    sourceWallet.assertCurrency(normCurr);
                    targetWallet.assertCurrency(normCurr);

                    var srcLimit = tierLimitsProperties.limitFor(sourceWallet.getTier());
                    var tgtLimit = tierLimitsProperties.limitFor(targetWallet.getTier());
                    sourceWallet.debitForTransfer(
                            amountMinor,
                            true,
                            srcLimit.getPerTxCapMinor(),
                            srcLimit.getDailyCapMinor(),
                            LocalDate.ofInstant(now, ZoneOffset.UTC)
                    );
                    BigInteger sweptMinor = targetWallet.receiveIncomingWithSweep(amountMinor, tgtLimit.getMaxHoldingMinor());
                    BigInteger creditedTarget = amountMinor.subtract(sweptMinor);
                    walletRepository.save(sourceWallet);
                    walletRepository.save(targetWallet);

                    String execId = "exec-prv-" + UUID.randomUUID().toString().substring(0, 10);
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-prd-" + UUID.randomUUID().toString().substring(0, 12),
                            execId,
                            CbdcLedgerEntry.EntryType.P2P_DEBIT,
                            normSource,
                            null,
                            amountMinor,
                            normCurr,
                            sourceWallet.getBalanceMinor(),
                            normTrace,
                            now,
                            normTxId
                    ));
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-prc-" + UUID.randomUUID().toString().substring(0, 12),
                            execId,
                            CbdcLedgerEntry.EntryType.P2P_CREDIT,
                            normTarget,
                            null,
                            creditedTarget,
                            normCurr,
                            targetWallet.getBalanceMinor(),
                            normTrace,
                            now,
                            normTxId
                    ));
                    if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                        linkedDeposit.assertCurrency(normCurr);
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
                                normTxId
                        ));
                    }

                    BigInteger threshold = privacyProperties.getSmallValueThresholdMinor();
                    CbdcPrivacyPaymentRecord preview = CbdcPrivacyPaymentRecord.create(
                            normTxId, execId, normSource, normTarget, normIdem,
                            amountMinor, sweptMinor, normCurr, threshold,
                            "aud-pending", "evt-pending", normTrace, reqHash, "{}", now
                    );
                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_14,
                            "APPROVED",
                            "Settled privacy transfer " + normTxId + " level=" + preview.disclosureLevel()
                                    + " amount=" + amountMinor,
                            preview.payerAlias(),
                            null,
                            preview.payerAlias(),
                            normTrace,
                            now
                    );
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", "PrivacyPaymentSettled");
                    payload.put("journeyCode", "CB-14");
                    payload.put("executionId", execId);
                    payload.put("transferId", normTxId);
                    payload.put("payerAlias", preview.payerAlias());
                    payload.put("payeeAlias", preview.payeeAlias());
                    payload.put("disclosureLevel", preview.disclosureLevel().name());
                    payload.put("identityDisclosed", preview.identityDisclosed());
                    payload.put("amountMinor", amountMinor.toString());
                    payload.put("currency", normCurr);
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox(
                            "cbdc.privacy.payment.settled.v1",
                            "com.amanahfi.cbdc.privacy.payment.settled.v1",
                            preview.payerAlias(),
                            normTrace,
                            now,
                            payload
                    );
                    CbdcPrivacyPaymentResult result = new CbdcPrivacyPaymentResult(
                            normTxId,
                            execId,
                            preview.payerAlias(),
                            preview.payeeAlias(),
                            preview.disclosureLevel(),
                            preview.identityDisclosed(),
                            threshold,
                            amountMinor,
                            sweptMinor,
                            sourceWallet.getBalanceMinor(),
                            targetWallet.getBalanceMinor(),
                            normCurr,
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    privacyPaymentRepository.save(new CbdcPrivacyPaymentRecord(
                            normTxId,
                            execId,
                            normSource,
                            normTarget,
                            preview.payerAlias(),
                            preview.payeeAlias(),
                            normIdem,
                            preview.disclosureLevel(),
                            preview.identityDisclosed(),
                            amountMinor,
                            sweptMinor,
                            threshold,
                            normCurr,
                            auditId,
                            eventId,
                            normTrace,
                            reqHash,
                            toJson(result),
                            now
                    ));
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordMaskedPrivacyDenialAudit(normTxId, normSource, denied, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                CbdcLedgerWallet src = requireWalletForUpdate(normSource);
                src.assertOwnedBy(callerSubject);
                return checkPrivacyPaymentReplay(normSource, normIdem, normTxId, reqHash)
                        .or(() -> checkIdempotency(scope, normIdem, reqHash, now, CbdcPrivacyPaymentResult.class)
                                .map(CbdcPrivacyPaymentResult::asReplay))
                        .orElseThrow(() -> new CbdcJourneyException(409, "idempotency_conflict",
                                "Concurrent privacy payment conflict for transferId=" + normTxId));
            });
        }
    }

    public CbdcPrivacyPaymentRecord inspectPrivacyPaymentAudit(String transferId) {
        if (transferId == null || transferId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "transferId is required");
        }
        String normTxId = CbdcTransferIdPolicy.normalize(transferId);
        return privacyPaymentRepository.findByTransferId(normTxId)
                .orElseThrow(() -> new CbdcJourneyException(404, "transfer_not_found",
                        "Privacy payment not found: " + normTxId));
    }

    private void assertTouristActiveIfPresent(String walletId, Instant now) {
        touristWalletRepository.findByWalletId(walletId).ifPresent(tw -> tw.assertUsable(now));
    }

    private void assertTouristActiveForPairIfPresent(String firstWalletId, String secondWalletId, Instant now) {
        assertTouristActiveIfPresent(firstWalletId, now);
        assertTouristActiveIfPresent(secondWalletId, now);
    }

    private void recordMaskedPrivacyDenialAudit(
            String transferId,
            String sourceWalletId,
            CbdcJourneyDeniedException denied,
            String traceparent,
            Instant now
    ) {
        String maskedPayer = CbdcPrivacyPaymentRecord.aliasFor("PAYER", transferId, sourceWalletId);
        recordAudit(
                CbdcJourneyCode.CB_14,
                "DENIED",
                "Denied privacy transfer " + transferId + " reason=" + denied.code(),
                maskedPayer,
                null,
                maskedPayer,
                traceparent,
                now
        );
    }

    private Optional<CbdcPrivacyPaymentResult> checkPrivacyPaymentReplay(
            String payerWalletId,
            String idempotencyKey,
            String transferId,
            String reqHash
    ) {
        Optional<CbdcPrivacyPaymentRecord> byId = privacyPaymentRepository.findByTransferId(transferId);
        if (byId.isPresent()) {
            CbdcPrivacyPaymentRecord rec = byId.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "transferId already processed with different payload: " + transferId);
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcPrivacyPaymentResult.class).asReplay());
        }
        Optional<CbdcPrivacyPaymentRecord> byPayerIdem =
                privacyPaymentRepository.findByPayerWalletIdAndIdempotencyKey(payerWalletId, idempotencyKey);
        if (byPayerIdem.isPresent()) {
            CbdcPrivacyPaymentRecord rec = byPayerIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different privacy payment payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcPrivacyPaymentResult.class).asReplay());
        }
        return Optional.empty();
    }

    public CbdcInterbankSettlementResult settleInterbankCebm24x7(
            String callerSubject,
            String settlementId,
            String senderWalletId,
            String receiverWalletId,
            BigInteger amountMinor,
            String currency,
            CbdcInterbankSettlement.SettlementWindow settlementWindow,
            String idempotencyKey,
            String traceparent
    ) {
        if (settlementId == null || settlementId.isBlank()
                || senderWalletId == null || senderWalletId.isBlank()
                || receiverWalletId == null || receiverWalletId.isBlank()
                || currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "settlementId, senderWalletId, receiverWalletId, and currency are required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Interbank settlement amountMinor must be positive");
        }
        String normSettleId = CbdcTransferIdPolicy.normalize(settlementId);
        String normSender = senderWalletId.trim();
        String normReceiver = receiverWalletId.trim();
        if (normSender.equals(normReceiver)) {
            throw new CbdcJourneyDeniedException(422, "same_wallet_not_allowed",
                    "Sender and receiver CeBM wallets must differ");
        }
        fundRateLimiter.checkAndConsume(callerSubject, normSender);
        String normCurr = currency.trim().toUpperCase();
        CbdcInterbankSettlement.SettlementWindow effectiveWindow =
                settlementWindow == null ? CbdcInterbankSettlement.SettlementWindow.OFF_HOURS_24X7 : settlementWindow;
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_16_INTERBANK:" + CbdcTraceparentSupport.sha256Hex(normSender + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "settlementId", normSettleId,
                "senderWalletId", normSender,
                "receiverWalletId", normReceiver,
                "amountMinor", amountMinor.toString(),
                "currency", normCurr,
                "settlementWindow", effectiveWindow.name()
        ));
        try {
            return executeInTx(() -> {
                LockedWallets locked = lockDistinctWallets(normSender, normReceiver);
                CbdcLedgerWallet senderWallet = locked.source();
                CbdcLedgerWallet receiverWallet = locked.target();
                CbdcDepositAccount linkedDeposit = locked.targetDeposit();
                try {
                    senderWallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_16, "DENIED", denied.getMessage(),
                            callerSubject, null, normSender, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
                Optional<CbdcInterbankSettlementResult> replay = checkInterbankReplay(
                        normSender, normIdem, normSettleId, reqHash);
                if (replay.isPresent()) {
                    return replay.get();
                }
                Optional<CbdcInterbankSettlementResult> idemReplay = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcInterbankSettlementResult.class);
                if (idemReplay.isPresent()) {
                    return idemReplay.get().asReplay();
                }
                try {
                    senderWallet.assertActive();
                    receiverWallet.assertActive();
                    assertTouristActiveForPairIfPresent(normSender, normReceiver, now);
                    senderWallet.assertCurrency(normCurr);
                    receiverWallet.assertCurrency(normCurr);
                    if (linkedDeposit != null) {
                        linkedDeposit.assertCurrency(normCurr);
                    }
                    String execId = "exec-cebm-" + UUID.randomUUID().toString().substring(0, 10);
                    CbdcInterbankSettlement preview = CbdcInterbankSettlement.settleAtomic(
                            normSettleId, execId, normSender, senderWallet.getLfiCode(),
                            normReceiver, receiverWallet.getLfiCode(), amountMinor, BigInteger.ZERO,
                            normCurr, effectiveWindow, normIdem, "aud-pending", "evt-pending",
                            normTrace, reqHash, "{}", now
                    );
                    senderWallet.debitForTransfer(
                            amountMinor, false, null, null, LocalDate.ofInstant(now, ZoneOffset.UTC));
                    BigInteger receiverMaxHolding = tierLimitsProperties.limitFor(receiverWallet.getTier()).getMaxHoldingMinor();
                    BigInteger sweptMinor = receiverWallet.receiveIncomingWithSweep(amountMinor, receiverMaxHolding);
                    BigInteger creditedMinor = amountMinor.subtract(sweptMinor);

                    walletRepository.save(senderWallet);
                    walletRepository.save(receiverWallet);

                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-ibd-" + UUID.randomUUID().toString().substring(0, 12),
                            execId, CbdcLedgerEntry.EntryType.CEBM_INTERBANK_DEBIT,
                            normSender, null, amountMinor, normCurr,
                            senderWallet.getBalanceMinor(), normTrace, now, normSettleId
                    ));
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-ibc-" + UUID.randomUUID().toString().substring(0, 12),
                            execId, CbdcLedgerEntry.EntryType.CEBM_INTERBANK_CREDIT,
                            normReceiver, null, creditedMinor, normCurr,
                            receiverWallet.getBalanceMinor(), normTrace, now, normSettleId
                    ));
                    if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                        linkedDeposit.credit(sweptMinor);
                        depositAccountRepository.save(linkedDeposit);
                        ledgerEntryRepository.save(new CbdcLedgerEntry(
                                "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                                execId, CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                                normReceiver, linkedDeposit.getDepositAccountId(), sweptMinor, normCurr,
                                linkedDeposit.getBalanceMinor(), normTrace, now, normSettleId
                        ));
                    }

                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_16,
                            "APPROVED",
                            "Settled 24/7 CeBM interbank " + normSettleId + " " + senderWallet.getLfiCode()
                                    + "->" + receiverWallet.getLfiCode() + " window=" + preview.settlementWindow(),
                            callerSubject,
                            null,
                            normSender,
                            normTrace,
                            now
                    );
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", "InterbankCebmSettled");
                    payload.put("journeyCode", "CB-16");
                    payload.put("executionId", execId);
                    payload.put("settlementId", normSettleId);
                    payload.put("senderWalletId", normSender);
                    payload.put("senderLfiCode", senderWallet.getLfiCode());
                    payload.put("receiverWalletId", normReceiver);
                    payload.put("receiverLfiCode", receiverWallet.getLfiCode());
                    payload.put("settlementWindow", preview.settlementWindow().name());
                    payload.put("amountMinor", amountMinor.toString());
                    payload.put("sweptToDepositMinor", sweptMinor.toString());
                    payload.put("currency", normCurr);
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox(
                            "cbdc.interbank.settled.v1",
                            "com.amanahfi.cbdc.interbank.settled.v1",
                            normSender,
                            normTrace,
                            now,
                            payload
                    );
                    CbdcInterbankSettlementResult result = new CbdcInterbankSettlementResult(
                            normSettleId,
                            execId,
                            normSender,
                            senderWallet.getLfiCode(),
                            normReceiver,
                            receiverWallet.getLfiCode(),
                            preview.settlementWindow(),
                            CbdcInterbankSettlement.Status.SETTLED,
                            amountMinor,
                            sweptMinor,
                            senderWallet.getBalanceMinor(),
                            receiverWallet.getBalanceMinor(),
                            normCurr,
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    interbankSettlementRepository.save(CbdcInterbankSettlement.settleAtomic(
                            normSettleId, execId, normSender, senderWallet.getLfiCode(),
                            normReceiver, receiverWallet.getLfiCode(), amountMinor, sweptMinor,
                            normCurr, preview.settlementWindow(), normIdem, auditId, eventId,
                            normTrace, reqHash, toJson(result), now
                    ));
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_16, "DENIED", denied.getMessage(),
                            callerSubject, null, normSender, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                CbdcLedgerWallet src = requireWalletForUpdate(normSender);
                src.assertOwnedBy(callerSubject);
                return checkInterbankReplay(normSender, normIdem, normSettleId, reqHash)
                        .or(() -> checkIdempotency(scope, normIdem, reqHash, now, CbdcInterbankSettlementResult.class)
                                .map(CbdcInterbankSettlementResult::asReplay))
                        .orElseThrow(() -> new CbdcJourneyException(409, "idempotency_conflict",
                                "Concurrent interbank settlement conflict for settlementId=" + normSettleId));
            });
        }
    }

    private Optional<CbdcInterbankSettlementResult> checkInterbankReplay(
            String senderWalletId,
            String idempotencyKey,
            String settlementId,
            String reqHash
    ) {
        Optional<CbdcInterbankSettlement> byId = interbankSettlementRepository.findBySettlementId(settlementId);
        if (byId.isPresent()) {
            CbdcInterbankSettlement rec = byId.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "settlementId already processed with different payload: " + settlementId);
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcInterbankSettlementResult.class).asReplay());
        }
        Optional<CbdcInterbankSettlement> bySenderIdem =
                interbankSettlementRepository.findBySenderWalletIdAndIdempotencyKey(senderWalletId, idempotencyKey);
        if (bySenderIdem.isPresent()) {
            CbdcInterbankSettlement rec = bySenderIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different interbank settlement payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcInterbankSettlementResult.class).asReplay());
        }
        return Optional.empty();
    }

    public CbdcSupervisoryReportResult captureSupervisoryReport(
            String observerSubject,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_17_OBSERVER:" + observerSubject;
        String reqHash = canonicalHash(Map.of("observer", observerSubject, "action", "CAPTURE_SUPERVISORY_REPORT"));
        return executeInTx(() -> {
            Optional<CbdcSupervisoryReportResult> replay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcSupervisoryReportResult.class);
            if (replay.isPresent()) {
                return replay.get();
            }
            String reportId = "obs-" + UUID.randomUUID().toString().substring(0, 12);
            CbdcSupervisorySnapshot snapshot = computeSupervisorySnapshot(reportId, now);
            String auditId = recordAudit(
                    CbdcJourneyCode.CB_17,
                    "APPROVED",
                    "CBUAE observer snapshot " + reportId + " active=" + snapshot.activeWallets()
                            + " frozen=" + snapshot.frozenWallets() + " circulation=" + snapshot.totalCirculationMinor(),
                    observerSubject,
                    null,
                    "CBUAE-OBSERVER",
                    normTrace,
                    now
            );
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventName", "SupervisoryObserverReported");
            payload.put("journeyCode", "CB-17");
            payload.put("reportId", reportId);
            payload.put("observerSubject", observerSubject);
            payload.put("activeWallets", snapshot.activeWallets());
            payload.put("frozenWallets", snapshot.frozenWallets());
            payload.put("onlineCirculationMinor", snapshot.onlineCirculationMinor().toString());
            payload.put("offlineFloatMinor", snapshot.offlineFloatMinor().toString());
            payload.put("totalCirculationMinor", snapshot.totalCirculationMinor().toString());
            payload.put("totalDailySpentMinor", snapshot.totalDailySpentMinor().toString());
            payload.put("settledInterbankCount", snapshot.settledInterbankCount());
            payload.put("auditedDecisionCount", snapshot.auditedDecisionCount());
            payload.put("occurredAt", now.toString());
            String eventId = appendOutbox(
                    "cbdc.supervisory.reported.v1",
                    "com.amanahfi.cbdc.supervisory.reported.v1",
                    "CBUAE-OBSERVER",
                    normTrace,
                    now,
                    payload
            );
            CbdcSupervisoryReportResult saved = supervisoryReportRepository.save(
                    CbdcSupervisoryReportResult.fromSnapshot(snapshot, observerSubject, auditId, eventId, normTrace)
            );
            saveIdempotencySuccess(scope, normIdem, reqHash, saved, now);
            return saved;
        });
    }

    @Transactional(readOnly = true)
    public CbdcSupervisorySnapshot inspectSupervisorySummary() {
        Instant now = Instant.now(clock);
        return computeSupervisorySnapshot("live-" + now.toEpochMilli(), now);
    }

    private CbdcSupervisorySnapshot computeSupervisorySnapshot(String reportId, Instant now) {
        LocalDate utcToday = LocalDate.ofInstant(now, ZoneOffset.UTC);
        List<CbdcLedgerWallet> wallets = walletRepository.findAll();
        long activeCount = 0L;
        long frozenCount = 0L;
        List<String> frozenIds = new ArrayList<>();
        List<String> nearLimitIds = new ArrayList<>();
        BigInteger onlineTotal = BigInteger.ZERO;
        BigInteger offlineTotal = BigInteger.ZERO;
        BigInteger dailyTotal = BigInteger.ZERO;
        BigInteger bpsScale = BigInteger.valueOf(10_000L);
        BigInteger nearBps = BigInteger.valueOf(supervisoryProperties.getNearLimitRatioBps());

        for (CbdcLedgerWallet w : wallets) {
            if (w.isFrozen()) {
                frozenCount++;
                frozenIds.add(w.getWalletId());
            } else {
                activeCount++;
            }
            onlineTotal = onlineTotal.add(w.getBalanceMinor());
            offlineTotal = offlineTotal.add(w.getOfflineBalanceMinor());
            BigInteger todaySpent = utcToday.equals(w.getDailySpentDate()) ? w.getDailySpentMinor() : BigInteger.ZERO;
            dailyTotal = dailyTotal.add(todaySpent);
            BigInteger dailyCap = tierLimitsProperties.limitFor(w.getTier()).getDailyCapMinor();
            if (dailyCap.compareTo(BigInteger.ZERO) > 0
                    && todaySpent.multiply(bpsScale).compareTo(dailyCap.multiply(nearBps)) >= 0) {
                nearLimitIds.add(w.getWalletId());
            }
        }
        return CbdcSupervisorySnapshot.capture(
                reportId,
                activeCount,
                frozenCount,
                frozenIds,
                onlineTotal,
                offlineTotal,
                dailyTotal,
                interbankSettlementRepository.countAll(),
                auditRepository.countAll(),
                nearLimitIds,
                now
        );
    }

    public CbdcShariaMerchantClassification upsertShariaClassification(
            String callerSubject,
            String walletId,
            String merchantId,
            String mcc,
            String purposeCode,
            String acquirerRef,
            String idempotencyKey,
            String traceparent
    ) {
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        Instant now = Instant.now(clock);
        CbdcShariaMerchantClassification candidate = CbdcShariaMerchantClassification.create(
                walletId, merchantId, mcc, purposeCode, acquirerRef, callerSubject, now);
        String normIdem = idempotencyKey.trim();
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_15_CLS:" + CbdcTraceparentSupport.sha256Hex(candidate.walletId()).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "walletId", candidate.walletId(),
                "merchantId", candidate.merchantId(),
                "mcc", candidate.mcc(),
                "purposeCode", candidate.purposeCode(),
                "acquirerRef", candidate.acquirerRef()
        ));
        return executeInTx(() -> {
            Optional<CbdcShariaMerchantClassification> replay = checkIdempotency(
                    scope, normIdem, reqHash, now, CbdcShariaMerchantClassification.class);
            if (replay.isPresent()) {
                return replay.get();
            }
            walletRepository.findById(candidate.walletId()).orElseThrow(() ->
                    new CbdcJourneyException(404, "wallet_not_found", "Unknown walletId: " + candidate.walletId()));
            CbdcShariaMerchantClassification saved = shariaClassificationRepository.save(candidate);
            recordAudit(
                    CbdcJourneyCode.CB_15,
                    "CLASSIFICATION_ATTESTED",
                    "Trusted Sharia classification merchant=" + saved.merchantId()
                            + " mcc=" + saved.mcc()
                            + " purpose=" + saved.purposeCode()
                            + " acquirerRef=" + saved.acquirerRef(),
                    callerSubject,
                    null,
                    saved.walletId(),
                    normTrace,
                    now
            );
            saveIdempotencySuccess(scope, normIdem, reqHash, saved, now);
            return saved;
        });
    }

    public CbdcShariaMerchantClassification getShariaClassification(String walletId) {
        if (walletId == null || walletId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "walletId is required");
        }
        return shariaClassificationRepository.findByWalletId(walletId.trim()).orElseThrow(() ->
                new CbdcJourneyException(404, "sharia_classification_not_found",
                        "No trusted Sharia classification for walletId: " + walletId.trim()));
    }

    public CbdcShariaScreeningResult executeShariaCompliantTransfer(
            String callerSubject,
            String screeningId,
            String senderWalletId,
            String receiverWalletId,
            String mcc,
            String purposeCode,
            BigInteger amountMinor,
            String currency,
            String idempotencyKey,
            String traceparent
    ) {
        if (screeningId == null || screeningId.isBlank()
                || senderWalletId == null || senderWalletId.isBlank()
                || receiverWalletId == null || receiverWalletId.isBlank()
                || mcc == null || mcc.isBlank()
                || purposeCode == null || purposeCode.isBlank()
                || currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "screeningId, senderWalletId, receiverWalletId, mcc, purposeCode, and currency are required");
        }
        if (idempotencyKey == null || idempotencyKey.trim().length() < 8 || idempotencyKey.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_idempotency_key",
                    "Idempotency-Key header (8..128 chars) is required");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Sharia transfer amountMinor must be positive");
        }
        String normScreeningId = CbdcTransferIdPolicy.normalize(screeningId);
        String normSender = senderWalletId.trim();
        String normReceiver = receiverWalletId.trim();
        if (normSender.equals(normReceiver)) {
            throw new CbdcJourneyDeniedException(422, "same_wallet_not_allowed",
                    "Sender and receiver wallets must differ");
        }
        fundRateLimiter.checkAndConsume(callerSubject, normSender);
        String normMcc = mcc.trim().toUpperCase();
        String normPurpose = purposeCode.trim().toUpperCase();
        String normCurr = currency.trim().toUpperCase();
        String normIdem = idempotencyKey.trim();
        Instant now = Instant.now(clock);
        String normTrace = CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        String scope = "CB_15_SHARIA:" + CbdcTraceparentSupport.sha256Hex(normSender + ":" + callerSubject).substring(0, 32);
        String reqHash = canonicalHash(Map.of(
                "screeningId", normScreeningId,
                "senderWalletId", normSender,
                "receiverWalletId", normReceiver,
                "mcc", normMcc,
                "purposeCode", normPurpose,
                "amountMinor", amountMinor.toString(),
                "currency", normCurr
        ));
        try {
            return executeInTx(() -> {
                LockedWallets locked = lockDistinctWallets(normSender, normReceiver);
                CbdcLedgerWallet senderWallet = locked.source();
                CbdcLedgerWallet receiverWallet = locked.target();
                CbdcDepositAccount linkedDeposit = locked.targetDeposit();
                try {
                    senderWallet.assertOwnedBy(callerSubject);
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_15, "DENIED", denied.getMessage(),
                            callerSubject, null, normSender, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
                Optional<CbdcShariaScreeningResult> replay = checkShariaReplay(
                        normSender, normIdem, normScreeningId, reqHash);
                if (replay.isPresent()) {
                    return replay.get();
                }
                Optional<CbdcShariaScreeningResult> idemReplay = checkIdempotency(
                        scope, normIdem, reqHash, now, CbdcShariaScreeningResult.class);
                if (idemReplay.isPresent()) {
                    return idemReplay.get().asReplay();
                }
                try {
                    senderWallet.assertActive();
                    receiverWallet.assertActive();
                    assertTouristActiveForPairIfPresent(normSender, normReceiver, now);
                    senderWallet.assertCurrency(normCurr);
                    receiverWallet.assertCurrency(normCurr);
                    if (linkedDeposit != null) {
                        linkedDeposit.assertCurrency(normCurr);
                    }
                    CbdcShariaMerchantClassification trusted = shariaClassificationRepository
                            .findByWalletId(normReceiver)
                            .orElseThrow(() -> new CbdcJourneyDeniedException(
                                    422,
                                    "sharia_classification_unverified",
                                    "Receiver wallet has no trusted Sharia merchant/acquirer classification: " + normReceiver
                            ));
                    CbdcShariaScreening preview = trusted.verifyAndEvaluate(
                            normScreeningId, normSender, normMcc, normPurpose,
                            shariaProperties.getBoardRuleId(), amountMinor, normCurr,
                            shariaProperties.getProhibitedMccs(), shariaProperties.getProhibitedPurposes(), now
                    );
                    String verifiedMcc = trusted.mcc();
                    String verifiedPurpose = trusted.purposeCode();
                    var srcLimit = tierLimitsProperties.limitFor(senderWallet.getTier());
                    var tgtLimit = tierLimitsProperties.limitFor(receiverWallet.getTier());
                    senderWallet.debitForTransfer(
                            amountMinor, true, srcLimit.getPerTxCapMinor(), srcLimit.getDailyCapMinor(),
                            LocalDate.ofInstant(now, ZoneOffset.UTC));
                    BigInteger sweptMinor = receiverWallet.receiveIncomingWithSweep(amountMinor, tgtLimit.getMaxHoldingMinor());
                    BigInteger creditedMinor = amountMinor.subtract(sweptMinor);

                    walletRepository.save(senderWallet);
                    walletRepository.save(receiverWallet);

                    String execId = "exec-shr-" + UUID.randomUUID().toString().substring(0, 10);
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-shd-" + UUID.randomUUID().toString().substring(0, 12),
                            execId, CbdcLedgerEntry.EntryType.SHARIA_COMPLIANT_DEBIT,
                            normSender, null, amountMinor, normCurr,
                            senderWallet.getBalanceMinor(), normTrace, now, normScreeningId
                    ));
                    ledgerEntryRepository.save(new CbdcLedgerEntry(
                            "ent-shc-" + UUID.randomUUID().toString().substring(0, 12),
                            execId, CbdcLedgerEntry.EntryType.SHARIA_COMPLIANT_CREDIT,
                            normReceiver, null, creditedMinor, normCurr,
                            receiverWallet.getBalanceMinor(), normTrace, now, normScreeningId
                    ));
                    if (sweptMinor.compareTo(BigInteger.ZERO) > 0 && linkedDeposit != null) {
                        linkedDeposit.credit(sweptMinor);
                        depositAccountRepository.save(linkedDeposit);
                        ledgerEntryRepository.save(new CbdcLedgerEntry(
                                "ent-swc-" + UUID.randomUUID().toString().substring(0, 12),
                                execId, CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT,
                                normReceiver, linkedDeposit.getDepositAccountId(), sweptMinor, normCurr,
                                linkedDeposit.getBalanceMinor(), normTrace, now, normScreeningId
                        ));
                    }

                    String auditId = recordAudit(
                            CbdcJourneyCode.CB_15,
                            "APPROVED",
                            "Sharia-compliant settlement " + normScreeningId + " rule=" + preview.shariaBoardRuleId()
                                    + " mcc=" + verifiedMcc + " purpose=" + verifiedPurpose
                                    + " acquirerRef=" + trusted.acquirerRef(),
                            callerSubject,
                            null,
                            normSender,
                            normTrace,
                            now
                    );
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("eventName", "ShariaTransferSettled");
                    payload.put("journeyCode", "CB-15");
                    payload.put("executionId", execId);
                    payload.put("screeningId", normScreeningId);
                    payload.put("senderWalletId", normSender);
                    payload.put("receiverWalletId", normReceiver);
                    payload.put("mcc", verifiedMcc);
                    payload.put("purposeCode", verifiedPurpose);
                    payload.put("shariaBoardRuleId", preview.shariaBoardRuleId());
                    payload.put("decision", preview.decision().name());
                    payload.put("amountMinor", amountMinor.toString());
                    payload.put("sweptToDepositMinor", sweptMinor.toString());
                    payload.put("currency", normCurr);
                    payload.put("occurredAt", now.toString());
                    String eventId = appendOutbox(
                            "cbdc.sharia.settled.v1",
                            "com.amanahfi.cbdc.sharia.settled.v1",
                            normSender,
                            normTrace,
                            now,
                            payload
                    );
                    CbdcShariaScreeningResult result = new CbdcShariaScreeningResult(
                            normScreeningId,
                            execId,
                            normSender,
                            normReceiver,
                            verifiedMcc,
                            verifiedPurpose,
                            preview.shariaBoardRuleId(),
                            preview.decision(),
                            amountMinor,
                            sweptMinor,
                            senderWallet.getBalanceMinor(),
                            receiverWallet.getBalanceMinor(),
                            normCurr,
                            auditId,
                            eventId,
                            normTrace,
                            false,
                            now
                    );
                    shariaScreeningRepository.save(CbdcShariaScreening.createSettled(
                            normScreeningId, execId, normSender, normReceiver, verifiedMcc, verifiedPurpose,
                            preview.shariaBoardRuleId(), amountMinor, sweptMinor, normCurr,
                            shariaProperties.getProhibitedMccs(), shariaProperties.getProhibitedPurposes(),
                            normIdem, auditId, eventId, normTrace, reqHash, toJson(result), now
                    ));
                    saveIdempotencySuccess(scope, normIdem, reqHash, result, now);
                    return result;
                } catch (CbdcJourneyDeniedException denied) {
                    recordAudit(CbdcJourneyCode.CB_15, "DENIED", denied.getMessage(),
                            callerSubject, null, normSender, normTrace, now);
                    saveIdempotencyDenial(scope, normIdem, reqHash, denied, now);
                    throw denied;
                }
            });
        } catch (DataIntegrityViolationException conflict) {
            return executeInTx(() -> {
                CbdcLedgerWallet src = requireWalletForUpdate(normSender);
                src.assertOwnedBy(callerSubject);
                return checkShariaReplay(normSender, normIdem, normScreeningId, reqHash)
                        .or(() -> checkIdempotency(scope, normIdem, reqHash, now, CbdcShariaScreeningResult.class)
                                .map(CbdcShariaScreeningResult::asReplay))
                        .orElseThrow(() -> new CbdcJourneyException(409, "idempotency_conflict",
                                "Concurrent Sharia screening conflict for screeningId=" + normScreeningId));
            });
        }
    }

    private Optional<CbdcShariaScreeningResult> checkShariaReplay(
            String senderWalletId,
            String idempotencyKey,
            String screeningId,
            String reqHash
    ) {
        Optional<CbdcShariaScreening> byId = shariaScreeningRepository.findByScreeningId(screeningId);
        if (byId.isPresent()) {
            CbdcShariaScreening rec = byId.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "screeningId already processed with different payload: " + screeningId);
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcShariaScreeningResult.class).asReplay());
        }
        Optional<CbdcShariaScreening> bySenderIdem =
                shariaScreeningRepository.findBySenderWalletIdAndIdempotencyKey(senderWalletId, idempotencyKey);
        if (bySenderIdem.isPresent()) {
            CbdcShariaScreening rec = bySenderIdem.get();
            if (!rec.reqHash().equals(reqHash)) {
                throw new CbdcJourneyException(409, "idempotency_conflict",
                        "Idempotency-Key already processed with different Sharia screening payload");
            }
            return Optional.of(fromJson(rec.responseJson(), CbdcShariaScreeningResult.class).asReplay());
        }
        return Optional.empty();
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
