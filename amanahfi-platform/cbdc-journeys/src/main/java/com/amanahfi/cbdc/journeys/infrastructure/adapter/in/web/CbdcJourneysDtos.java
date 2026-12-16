package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDisbursementMode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcFreezeDecisionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransferResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyExecutionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrIssueResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrPaymentResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDeviceRegistrationResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineProvisionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineReconciliationResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrowResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuoteResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgePvpSettlementResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvpResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositConversionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositDirection;
import jakarta.validation.Valid;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransferResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPaymentRail;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristExitDefundResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWalletResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletFundingResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletSweepResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTierUpgradeResult;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcTierLimitsProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigInteger;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CbdcJourneysDtos {

    private CbdcJourneysDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CreateJourneyMandateRequest(
            @NotBlank String agentId,
            @NotBlank String holderWalletId,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull @Positive BigInteger perTxCapMinor,
            @NotNull @Positive BigInteger dailyCapMinor,
            @NotNull @PositiveOrZero BigInteger hitlThresholdMinor,
            @NotEmpty Set<String> allowedJourneys,
            @NotEmpty Set<@NotBlank String> allowedCounterparties,
            @NotEmpty Set<@NotBlank String> allowedCorridors,
            @NotNull Instant expiresAt
    ) {
    }

    public record JourneyMandateResponse(
            String mandateId,
            String agentId,
            String holderWalletId,
            CbdcJourneyMandate.Status status,
            String currency,
            BigInteger perTxCapMinor,
            BigInteger dailyCapMinor,
            BigInteger dailySpentMinor,
            BigInteger hitlThresholdMinor,
            Set<String> allowedJourneys,
            Set<String> allowedCounterparties,
            Set<String> allowedCorridors,
            Instant expiresAt,
            Instant revokedAt
    ) {
        public static JourneyMandateResponse from(CbdcJourneyMandate m, Instant now) {
            return new JourneyMandateResponse(
                    m.getMandateId(),
                    m.getAgentId(),
                    m.getHolderWalletId(),
                    m.effectiveStatus(now),
                    m.getCurrency(),
                    m.getPerTxCapMinor(),
                    m.getDailyCapMinor(),
                    m.getDailySpentMinor(),
                    m.getHitlThresholdMinor(),
                    m.getAllowedJourneys().stream().map(CbdcJourneyCode::wireCode).collect(java.util.stream.Collectors.toSet()),
                    m.getAllowedCounterparties(),
                    m.getAllowedCorridors(),
                    m.getExpiresAt(),
                    m.getRevokedAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record RevokeJourneyMandateRequest(@NotBlank @Size(min = 3, max = 256) String reason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ResolveHitlRequest(
            @NotNull Boolean approve,
            String note
    ) {
    }

    public record HitlChallengeResponse(
            String challengeId,
            String journeyCode,
            String mandateId,
            String actionFingerprint,
            CbdcHitlApproval.Status status,
            String initiatorAgentId,
            String approverId,
            boolean consumed,
            Instant expiresAt
    ) {
        public static HitlChallengeResponse from(CbdcHitlApproval a) {
            return new HitlChallengeResponse(
                    a.getChallengeId(),
                    a.getJourneyCode().wireCode(),
                    a.getMandateId(),
                    a.getActionFingerprint(),
                    a.getStatus(),
                    a.getInitiatorAgentId(),
                    a.getApproverId(),
                    a.isConsumed(),
                    a.getExpiresAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record UpsertKycRecordRequest(
            @NotNull CbdcKycRecord.Status status,
            @NotBlank @Size(min = 3, max = 128) String verificationRef,
            @Size(min = 2, max = 3) String passportCountry,
            @Size(min = 3, max = 64) String passportNumber,
            @Size(min = 64, max = 64) String passportHash
    ) {
        public UpsertKycRecordRequest(CbdcKycRecord.Status status, String verificationRef) {
            this(status, verificationRef, null, null, null);
        }
    }

    public record KycRecordResponse(
            String subject,
            CbdcKycRecord.Status status,
            String verifiedBy,
            String verificationRef,
            String passportCountry,
            String passportHash,
            Instant updatedAt
    ) {
        public static KycRecordResponse from(CbdcKycRecord record) {
            return new KycRecordResponse(
                    record.getSubject(),
                    record.getStatus(),
                    record.getVerifiedBy(),
                    record.getVerificationRef(),
                    record.getPassportCountry(),
                    record.getPassportHash(),
                    record.getUpdatedAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CbJ1OnboardingFundingRequest(
            @NotBlank String mandateId,
            @NotBlank String walletId,
            @NotBlank String lfiCode,
            @NotBlank String linkedDepositAccountId,
            @NotNull CbdcWalletTier tier,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull @PositiveOrZero BigInteger initialFundMinor,
            @Pattern(regexp = "^(PASSED|FAILED)$") String kycStatus
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CreateDepositAccountRequest(
            @NotBlank String depositAccountId,
            @NotBlank String lfiCode,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull @PositiveOrZero BigInteger initialBalanceMinor
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record FundWalletFromDepositRequest(
            @NotBlank String mandateId,
            @NotBlank String depositAccountId,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CbJ2PayRequest(
            @NotBlank String mandateId,
            @NotBlank String sourceWalletId,
            @NotBlank String targetId,
            @NotNull CbdcPaymentRail rail,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            String hitlChallengeId
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CbJ3DisbursementRequest(
            @NotBlank String mandateId,
            @NotBlank String sourceWalletId,
            @NotNull CbdcDisbursementMode mode,
            @NotEmpty List<@NotBlank String> recipientWalletIds,
            @NotNull @Positive BigInteger perRecipientMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull Boolean conditionMet,
            String hitlChallengeId
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record CbJ4CrossBorderPvpRequest(
            @NotBlank String mandateId,
            @NotBlank String sourceWalletId,
            @NotBlank String counterpartyId,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String sourceCurrency,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String targetCurrency,
            @NotNull @Positive BigInteger sourceAmountMinor,
            @NotNull @Min(1) Long fxRateBps,
            @NotBlank String corridor,
            String hitlChallengeId
    ) {
    }

    public record JourneyExecutionResponse(
            String executionId,
            String journeyCode,
            String status,
            String walletId,
            String mandateId,
            BigInteger settledMinor,
            BigInteger sweptToDepositMinor,
            BigInteger targetAmountMinor,
            String currency,
            String hitlChallengeId,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static JourneyExecutionResponse from(CbdcJourneyExecutionResult r) {
            return new JourneyExecutionResponse(
                    r.executionId(),
                    r.journeyCode().wireCode(),
                    r.status(),
                    r.walletId(),
                    r.mandateId(),
                    r.settledMinor(),
                    r.sweptToDepositMinor(),
                    r.targetAmountMinor(),
                    r.currency(),
                    r.hitlChallengeId(),
                    r.auditId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    public record LedgerWalletResponse(
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger balanceMinor,
            BigInteger depositSweptMinor,
            BigInteger offlineBalanceMinor,
            BigInteger offlineCapMinor,
            BigInteger maxHoldingMinor,
            BigInteger perTxCapMinor,
            boolean frozen,
            String freezeReason
    ) {
        public static LedgerWalletResponse from(CbdcLedgerWallet w) {
            return from(w, CbdcTierLimitsProperties.TierLimit.fromEnum(w.getTier()));
        }

        public static LedgerWalletResponse from(CbdcLedgerWallet w, CbdcTierLimitsProperties.TierLimit limit) {
            return new LedgerWalletResponse(
                    w.getWalletId(),
                    w.getLfiCode(),
                    w.getLinkedDepositAccountId() == null ? "" : w.getLinkedDepositAccountId(),
                    w.getTier(),
                    w.getCurrency(),
                    w.getBalanceMinor(),
                    w.getDepositSweptMinor(),
                    w.getOfflineBalanceMinor(),
                    w.getOfflineCapMinor(),
                    limit.getMaxHoldingMinor(),
                    limit.getPerTxCapMinor(),
                    w.isFrozen(),
                    w.getFreezeReason()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record OpenWalletRequest(
            @NotBlank String mandateId,
            @NotBlank String walletId,
            @NotBlank String lfiCode,
            String linkedDepositAccountId,
            @NotNull CbdcWalletTier tier,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency
    ) {
    }

    public record WalletRegistrationResponse(
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            boolean depositLinked,
            CbdcWalletTier tier,
            String currency,
            BigInteger balanceMinor,
            BigInteger maxHoldingMinor,
            boolean frozen
    ) {
        public static WalletRegistrationResponse from(CbdcLedgerWallet w, CbdcTierLimitsProperties.TierLimit limit) {
            return new WalletRegistrationResponse(
                    w.getWalletId(),
                    w.getLfiCode(),
                    w.getLinkedDepositAccountId(),
                    w.hasLinkedDepositAccount(),
                    w.getTier(),
                    w.getCurrency(),
                    w.getBalanceMinor(),
                    limit.getMaxHoldingMinor(),
                    w.isFrozen()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record IncomingTransferRequest(
            @NotBlank @Size(min = 3, max = 128) String transferId,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            String senderRef
    ) {
    }

    public record IncomingTransferResponse(
            String executionId,
            String transferId,
            String walletId,
            String linkedDepositAccountId,
            String status,
            BigInteger receivedMinor,
            BigInteger creditedWalletMinor,
            BigInteger sweptToDepositMinor,
            BigInteger walletBalanceAfterMinor,
            BigInteger depositBalanceAfterMinor,
            String currency,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static IncomingTransferResponse from(CbdcIncomingTransferResult r) {
            return new IncomingTransferResponse(
                    r.executionId(),
                    r.transferId(),
                    r.walletId(),
                    r.linkedDepositAccountId(),
                    r.status(),
                    r.receivedMinor(),
                    r.creditedWalletMinor(),
                    r.sweptToDepositMinor(),
                    r.walletBalanceAfterMinor(),
                    r.depositBalanceAfterMinor(),
                    r.currency(),
                    r.auditId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record FreezeDecisionRequest(
            @NotBlank @Pattern(regexp = "^(FREEZE|UNFREEZE)$") String decision,
            @NotBlank @Size(min = 3, max = 256) String reason
    ) {
    }

    public record WalletFreezeDecisionResponse(
            String auditId,
            String walletId,
            String decision,
            String reason,
            boolean frozen,
            String actorId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static WalletFreezeDecisionResponse from(CbdcFreezeDecisionResult r) {
            return new WalletFreezeDecisionResponse(
                    r.auditId(),
                    r.walletId(),
                    r.decision(),
                    r.reason(),
                    r.frozen(),
                    r.actorId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    public record SweepLedgerEntryResponse(
            String entryId,
            String executionId,
            String transferId,
            CbdcLedgerEntry.EntryType entryType,
            String walletId,
            String depositAccountId,
            BigInteger amountMinor,
            String currency,
            BigInteger balanceAfterMinor,
            String traceparent,
            Instant occurredAt
    ) {
        public static SweepLedgerEntryResponse from(CbdcLedgerEntry e) {
            return new SweepLedgerEntryResponse(
                    e.entryId(),
                    e.executionId(),
                    e.transferId(),
                    e.entryType(),
                    e.walletId(),
                    e.depositAccountId(),
                    e.amountMinor(),
                    e.currency(),
                    e.balanceAfterMinor(),
                    e.traceparent(),
                    e.occurredAt()
            );
        }
    }

    public record DepositAccountResponse(
            String depositAccountId,
            String lfiCode,
            String currency,
            BigInteger balanceMinor,
            long debitCount
    ) {
        public static DepositAccountResponse from(CbdcDepositAccount d) {
            return new DepositAccountResponse(
                    d.getDepositAccountId(),
                    d.getLfiCode(),
                    d.getCurrency(),
                    d.getBalanceMinor(),
                    d.getDebitCount()
            );
        }
    }

    public record WalletFundingResponse(
            String executionId,
            String journeyCode,
            String status,
            String walletId,
            String depositAccountId,
            String mandateId,
            BigInteger debitedDepositMinor,
            BigInteger creditedWalletMinor,
            BigInteger walletBalanceAfterMinor,
            BigInteger depositBalanceAfterMinor,
            String currency,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static WalletFundingResponse from(CbdcWalletFundingResult r) {
            return new WalletFundingResponse(
                    r.executionId(),
                    r.journeyCode().wireCode(),
                    r.status(),
                    r.walletId(),
                    r.depositAccountId(),
                    r.mandateId(),
                    r.debitedDepositMinor(),
                    r.creditedWalletMinor(),
                    r.walletBalanceAfterMinor(),
                    r.depositBalanceAfterMinor(),
                    r.currency(),
                    r.auditId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    public record LedgerEntryResponse(
            String entryId,
            String executionId,
            CbdcLedgerEntry.EntryType entryType,
            String walletId,
            String depositAccountId,
            BigInteger amountMinor,
            String currency,
            BigInteger balanceAfterMinor,
            String traceparent,
            Instant occurredAt
    ) {
        public static LedgerEntryResponse from(CbdcLedgerEntry e) {
            return new LedgerEntryResponse(
                    e.entryId(),
                    e.executionId(),
                    e.entryType(),
                    e.walletId(),
                    e.depositAccountId(),
                    e.amountMinor(),
                    e.currency(),
                    e.balanceAfterMinor(),
                    e.traceparent(),
                    e.occurredAt()
            );
        }
    }

    public record TierLimitItem(
            BigInteger maxHoldingMinor,
            BigInteger perTxCapMinor,
            BigInteger dailyCapMinor,
            BigInteger offlineCapMinor
    ) {
        public static TierLimitItem from(CbdcTierLimitsProperties.TierLimit limit) {
            return new TierLimitItem(
                    limit.getMaxHoldingMinor(),
                    limit.getPerTxCapMinor(),
                    limit.getDailyCapMinor(),
                    limit.getOfflineCapMinor()
            );
        }
    }

    public record TierLimitsConfigResponse(Map<CbdcWalletTier, TierLimitItem> tiers) {
        public static TierLimitsConfigResponse from(CbdcTierLimitsProperties props) {
            Map<CbdcWalletTier, TierLimitItem> map = new EnumMap<>(CbdcWalletTier.class);
            for (CbdcWalletTier tier : CbdcWalletTier.values()) {
                map.put(tier, TierLimitItem.from(props.limitFor(tier)));
            }
            return new TierLimitsConfigResponse(Map.copyOf(map));
        }
    }

    public record AuditDecisionResponse(
            String auditId,
            String journeyCode,
            String decision,
            String reason,
            String agentId,
            String mandateId,
            String walletId,
            String traceparent,
            Instant occurredAt
    ) {
        public static AuditDecisionResponse from(CbdcAuditDecision d) {
            return new AuditDecisionResponse(
                    d.auditId(),
                    d.journeyCode().wireCode(),
                    d.decision(),
                    d.reason(),
                    d.agentId(),
                    d.mandateId(),
                    d.walletId(),
                    d.traceparent(),
                    d.occurredAt()
            );
        }
    }

    public record OutboxRelayResponse(int publishedCount, int failedCount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record P2pTransferRequest(
            @NotBlank String sourceWalletId,
            @NotBlank String targetWalletId,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @Size(min = 3, max = 128) String transferId
    ) {
    }

    public record P2pTransferResponse(
            String executionId,
            String transferId,
            String sourceWalletId,
            String targetWalletId,
            BigInteger amountMinor,
            BigInteger creditedTargetMinor,
            BigInteger sweptToDepositMinor,
            BigInteger sourceBalanceAfterMinor,
            BigInteger targetBalanceAfterMinor,
            String currency,
            String status,
            String auditId,
            String confirmationEventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static P2pTransferResponse from(CbdcP2pTransferResult r) {
            return new P2pTransferResponse(
                    r.executionId(),
                    r.transferId(),
                    r.sourceWalletId(),
                    r.targetWalletId(),
                    r.amountMinor(),
                    r.creditedTargetMinor(),
                    r.sweptToDepositMinor(),
                    r.sourceBalanceAfterMinor(),
                    r.targetBalanceAfterMinor(),
                    r.currency(),
                    r.status(),
                    r.auditId(),
                    r.confirmationEventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }

        public static P2pTransferResponse from(CbdcP2pTransfer t) {
            return new P2pTransferResponse(
                    t.executionId(),
                    t.transferId(),
                    t.senderWalletId(),
                    t.recipientWalletId(),
                    t.amountMinor(),
                    t.amountMinor(),
                    BigInteger.ZERO,
                    null,
                    null,
                    t.currency(),
                    t.status(),
                    t.auditId(),
                    t.confirmationEventId(),
                    t.traceparent(),
                    false,
                    t.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record WalletActionRequest(@Size(min = 3, max = 256) String reason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record UpgradeWalletTierRequest(@NotNull CbdcWalletTier targetTier) {
    }

    public record WalletTierUpgradeResponse(
            String walletId,
            String previousTier,
            String tier,
            BigInteger maxHoldingMinor,
            BigInteger perTxCapMinor,
            BigInteger dailyCapMinor,
            BigInteger offlineCapMinor,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static WalletTierUpgradeResponse from(CbdcWalletTierUpgradeResult r) {
            return new WalletTierUpgradeResponse(
                    r.walletId(),
                    r.previousTier().name(),
                    r.tier().name(),
                    r.maxHoldingMinor(),
                    r.perTxCapMinor(),
                    r.dailyCapMinor(),
                    r.offlineCapMinor(),
                    r.auditId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record SweepWalletRequest(@PositiveOrZero BigInteger retainCapMinor) {
    }

    public record WalletSweepResponse(
            String executionId,
            String walletId,
            String depositAccountId,
            BigInteger sweptToDepositMinor,
            BigInteger walletBalanceMinor,
            BigInteger depositBalanceAfterMinor,
            String currency,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static WalletSweepResponse from(CbdcWalletSweepResult r) {
            return new WalletSweepResponse(
                    r.executionId(),
                    r.walletId(),
                    r.depositAccountId(),
                    r.sweptToDepositMinor(),
                    r.walletBalanceMinor(),
                    r.depositBalanceAfterMinor(),
                    r.currency(),
                    r.auditId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    public record OutboxEventResponse(
            String ceId,
            String topic,
            String ceType,
            String ceSpecversion,
            String ceSource,
            Instant ceTime,
            String traceparent,
            String mandateId,
            String deliveryStatus,
            Map<String, Object> payload
    ) {
        private static final TypeReference<Map<String, Object>> PAYLOAD_TYPE = new TypeReference<>() {};

        public static OutboxEventResponse from(CbdcOutboxEvent e, ObjectMapper mapper) {
            Map<String, Object> payload;
            try {
                payload = mapper.readValue(e.payloadJson(), PAYLOAD_TYPE);
            } catch (Exception ex) {
                payload = Map.of();
            }
            return new OutboxEventResponse(
                    e.ceId(),
                    e.topic(),
                    e.ceType(),
                    e.ceSpecversion(),
                    e.ceSource(),
                    e.ceTime(),
                    e.traceparent(),
                    e.mandateId(),
                    e.deliveryStatus().name(),
                    payload
            );
        }
    }

    public record ProblemDetailsResponse(
            String type,
            String title,
            int status,
            String detail,
            String code,
            String interactionId
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record IssueMerchantQrRequest(
            @NotBlank @Size(max = 128) String merchantWalletId,
            @NotBlank @Size(min = 3, max = 128) String merchantId,
            @NotNull CbdcMerchantQrCode.Channel channel,
            @NotNull CbdcMerchantQrCode.QrType qrType,
            @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @Min(30) @Max(86400) Long ttlSeconds
    ) {
    }

    public record MerchantQrResponse(
            String qrId,
            String merchantWalletId,
            String merchantId,
            String channel,
            String qrType,
            BigInteger amountMinor,
            String currency,
            String qrPayload,
            String status,
            Instant createdAt,
            Instant expiresAt,
            boolean idempotentReplay
    ) {
        public static MerchantQrResponse from(CbdcMerchantQrIssueResult r) {
            return new MerchantQrResponse(
                    r.qrId(),
                    r.merchantWalletId(),
                    r.merchantId(),
                    r.channel().name(),
                    r.qrType().name(),
                    r.amountMinor(),
                    r.currency(),
                    r.qrPayload(),
                    r.status().name(),
                    r.createdAt(),
                    r.expiresAt(),
                    r.idempotentReplay()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record PayMerchantQrRequest(
            @NotBlank @Size(max = 128) String sourceWalletId,
            @NotBlank @Size(max = 2048) String qrPayload,
            @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @Size(min = 3, max = 128) String transferId
    ) {
    }

    public record MerchantQrPaymentResponse(
            String paymentId,
            String executionId,
            String qrId,
            String merchantId,
            String sourceWalletId,
            String merchantWalletId,
            String channel,
            String qrType,
            BigInteger amountMinor,
            String currency,
            String status,
            BigInteger consumerBalanceAfterMinor,
            BigInteger merchantBalanceAfterMinor,
            BigInteger sweptToDepositMinor,
            String auditId,
            String confirmationEventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static MerchantQrPaymentResponse from(CbdcMerchantQrPaymentResult r) {
            return new MerchantQrPaymentResponse(
                    r.paymentId(),
                    r.executionId(),
                    r.qrId(),
                    r.merchantId(),
                    r.sourceWalletId(),
                    r.merchantWalletId(),
                    r.channel().name(),
                    r.qrType().name(),
                    r.amountMinor(),
                    r.currency(),
                    r.status(),
                    r.consumerBalanceAfterMinor(),
                    r.merchantBalanceAfterMinor(),
                    r.sweptToDepositMinor(),
                    r.auditId(),
                    r.confirmationEventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record RegisterOfflineDeviceRequest(
            @NotBlank @Size(max = 128) String walletId,
            @NotBlank @Size(min = 3, max = 128) String deviceId,
            @NotBlank @Size(max = 1024) String publicKeyBase64
    ) {
    }

    public record OfflineDeviceResponse(
            String deviceId,
            String walletId,
            long lastNonce,
            String lastVoucherHash,
            Instant registeredAt,
            boolean idempotentReplay
    ) {
        public static OfflineDeviceResponse from(CbdcOfflineDeviceRegistrationResult r) {
            return new OfflineDeviceResponse(
                    r.deviceId(),
                    r.walletId(),
                    r.lastNonce(),
                    r.lastVoucherHash(),
                    r.registeredAt(),
                    r.idempotentReplay()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ProvisionOfflineBalanceRequest(
            @NotBlank @Size(max = 128) String walletId,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency
    ) {
    }

    public record OfflineProvisionResponse(
            String executionId,
            String walletId,
            BigInteger provisionedMinor,
            BigInteger onlineBalanceAfterMinor,
            BigInteger offlineBalanceAfterMinor,
            BigInteger offlineCapMinor,
            String currency,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static OfflineProvisionResponse from(CbdcOfflineProvisionResult r) {
            return new OfflineProvisionResponse(
                    r.executionId(),
                    r.walletId(),
                    r.provisionedMinor(),
                    r.onlineBalanceAfterMinor(),
                    r.offlineBalanceAfterMinor(),
                    r.offlineCapMinor(),
                    r.currency(),
                    r.auditId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ReconcileOfflineVoucherRequest(
            @NotBlank @Size(min = 3, max = 128) String voucherId,
            @NotBlank @Size(max = 128) String payerWalletId,
            @NotBlank @Size(max = 128) String payeeWalletId,
            @NotBlank @Size(min = 3, max = 128) String deviceId,
            @Min(1) long counterNonce,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotBlank @Size(max = 128) String prevVoucherHash,
            @NotBlank @Size(max = 1024) String signatureBase64,
            @NotNull Instant issuedAt
    ) {
    }

    public record OfflineReconciliationResponse(
            String voucherId,
            String executionId,
            String payerWalletId,
            String payeeWalletId,
            String deviceId,
            long counterNonce,
            BigInteger amountMinor,
            String currency,
            String status,
            BigInteger payerOfflineBalanceAfterMinor,
            BigInteger payeeBalanceAfterMinor,
            BigInteger sweptToDepositMinor,
            String auditId,
            String confirmationEventId,
            String traceparent,
            boolean idempotentReplay,
            Instant reconciledAt
    ) {
        public static OfflineReconciliationResponse from(CbdcOfflineReconciliationResult r) {
            return new OfflineReconciliationResponse(
                    r.voucherId(),
                    r.executionId(),
                    r.payerWalletId(),
                    r.payeeWalletId(),
                    r.deviceId(),
                    r.counterNonce(),
                    r.amountMinor(),
                    r.currency(),
                    r.status(),
                    r.payerOfflineBalanceAfterMinor(),
                    r.payeeBalanceAfterMinor(),
                    r.sweptToDepositMinor(),
                    r.auditId(),
                    r.confirmationEventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.reconciledAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record LockProgrammableEscrowRequest(
            @NotBlank @Size(max = 128) String sourceWalletId,
            @NotBlank @Size(max = 128) String beneficiaryWalletId,
            @NotNull CbdcProgrammableEscrow.ProgramKind programKind,
            @NotBlank @Size(max = 128) String conditionType,
            @Size(max = 64) String allowedMerchantCategory,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @Min(30) @Max(86400) Long ttlSeconds
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ReleaseProgrammableEscrowRequest(
            @NotNull Boolean conditionMet,
            @Size(max = 64) String merchantCategory
    ) {
    }

    public record ProgrammableEscrowResponse(
            String escrowId,
            String executionId,
            String sourceWalletId,
            String beneficiaryWalletId,
            String programKind,
            String conditionType,
            String allowedMerchantCategory,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            String currency,
            String status,
            BigInteger sourceBalanceAfterMinor,
            BigInteger beneficiaryBalanceAfterMinor,
            String auditId,
            String confirmationEventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static ProgrammableEscrowResponse from(CbdcProgrammableEscrowResult r) {
            return new ProgrammableEscrowResponse(
                    r.escrowId(),
                    r.executionId(),
                    r.sourceWalletId(),
                    r.beneficiaryWalletId(),
                    r.programKind().name(),
                    r.conditionType(),
                    r.allowedMerchantCategory(),
                    r.amountMinor(),
                    r.sweptToDepositMinor(),
                    r.currency(),
                    r.status().name(),
                    r.sourceBalanceAfterMinor(),
                    r.beneficiaryBalanceAfterMinor(),
                    r.auditId(),
                    r.confirmationEventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record G2pAllocationItem(
            @NotBlank @Size(max = 128) String recipientWalletId,
            @NotNull @Positive BigInteger amountMinor
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record G2pDisburseRequest(
            @NotBlank @Size(max = 128) String sourceWalletId,
            @Size(min = 3, max = 128) String batchId,
            @NotNull CbdcG2pDisbursement.ProgramType programType,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotEmpty @Size(max = 100) List<@Valid G2pAllocationItem> allocations
    ) {
    }

    public record G2pDisburseResponse(
            String batchId,
            String executionId,
            String sourceWalletId,
            String programType,
            int recipientCount,
            BigInteger totalDisbursedMinor,
            BigInteger totalSweptMinor,
            BigInteger sourceBalanceAfterMinor,
            String currency,
            String status,
            List<CbdcG2pDisbursement.ItemOutcome> outcomes,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static G2pDisburseResponse from(CbdcG2pDisbursement.Result r) {
            return new G2pDisburseResponse(
                    r.batchId(),
                    r.executionId(),
                    r.sourceWalletId(),
                    r.programType().name(),
                    r.recipientCount(),
                    r.totalDisbursedMinor(),
                    r.totalSweptMinor(),
                    r.sourceBalanceAfterMinor(),
                    r.currency(),
                    r.status(),
                    r.outcomes(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record MbridgeFxQuoteRequest(
            @NotBlank @Size(max = 128) String walletId,
            @NotBlank @Size(max = 32) String corridor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String sourceCurrency,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String targetCurrency,
            @NotNull @Positive BigInteger sourceAmountMinor,
            @Min(30) @Max(86400) Integer ttlSeconds
    ) {
    }

    public record MbridgeFxQuoteResponse(
            String quoteId,
            String walletId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            BigInteger targetAmountMinor,
            String status,
            Instant createdAt,
            Instant expiresAt,
            boolean idempotentReplay
    ) {
        public static MbridgeFxQuoteResponse from(CbdcMbridgeFxQuoteResult r) {
            return new MbridgeFxQuoteResponse(
                    r.quoteId(),
                    r.walletId(),
                    r.corridor(),
                    r.sourceCurrency(),
                    r.targetCurrency(),
                    r.sourceAmountMinor(),
                    r.fxRateBps(),
                    r.targetAmountMinor(),
                    r.status().name(),
                    r.createdAt(),
                    r.expiresAt(),
                    r.idempotentReplay()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record MbridgePvpSettleRequest(
            @NotBlank @Size(max = 128) String quoteId,
            @NotBlank @Size(max = 128) String sourceWalletId,
            @NotBlank @Size(max = 128) String targetParticipantId,
            Boolean sanctionsHit
    ) {
    }

    public record MbridgePvpSettleResponse(
            String settlementId,
            String executionId,
            String quoteId,
            String sourceWalletId,
            String targetParticipantId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger aedLegDebitedMinor,
            long fxRateBps,
            BigInteger targetAmountMinor,
            BigInteger sourceBalanceAfterMinor,
            String mbridgeTxRef,
            boolean dryRun,
            String status,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static MbridgePvpSettleResponse from(CbdcMbridgePvpSettlementResult r) {
            return new MbridgePvpSettleResponse(
                    r.settlementId(),
                    r.executionId(),
                    r.quoteId(),
                    r.sourceWalletId(),
                    r.targetParticipantId(),
                    r.corridor(),
                    r.sourceCurrency(),
                    r.targetCurrency(),
                    r.aedLegDebitedMinor(),
                    r.fxRateBps(),
                    r.targetAmountMinor(),
                    r.sourceBalanceAfterMinor(),
                    r.mbridgeTxRef(),
                    r.dryRun(),
                    r.status(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record TokenisedDepositConvertRequest(
            @NotBlank @Size(max = 128) String walletId,
            @NotBlank @Size(max = 64) String issuerBankCode,
            @NotNull CbdcTokenisedDepositDirection direction,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull @Positive BigInteger amountMinor
    ) {
    }

    public record TokenisedDepositConvertResponse(
            String conversionId,
            String executionId,
            String tokenAccountId,
            String walletId,
            String issuerBankCode,
            String direction,
            String currency,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            BigInteger cbdcBalanceAfterMinor,
            BigInteger tokenisedBalanceAfterMinor,
            String status,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static TokenisedDepositConvertResponse from(CbdcTokenisedDepositConversionResult r) {
            return new TokenisedDepositConvertResponse(
                    r.conversionId(),
                    r.executionId(),
                    r.tokenAccountId(),
                    r.walletId(),
                    r.issuerBankCode(),
                    r.direction().name(),
                    r.currency(),
                    r.amountMinor(),
                    r.sweptToDepositMinor(),
                    r.cbdcBalanceAfterMinor(),
                    r.tokenisedBalanceAfterMinor(),
                    r.status(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record TokenisedAssetDvpSettleRequest(
            @Size(min = 3, max = 128) String dvpOrderId,
            @NotBlank @Size(max = 128) String buyerWalletId,
            @NotBlank @Size(max = 128) String sellerWalletId,
            @NotBlank @Size(max = 64) String assetRegistryId,
            @NotBlank @Size(max = 128) String assetId,
            @NotNull @Positive BigInteger assetQuantityUnits,
            @NotNull @Positive BigInteger cashAmountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            Boolean simulateDeliveryFailure
    ) {
    }

    public record TokenisedAssetDvpSettleResponse(
            String dvpOrderId,
            String executionId,
            String buyerWalletId,
            String sellerWalletId,
            String assetRegistryId,
            String assetId,
            BigInteger assetQuantityUnits,
            BigInteger cashAmountMinor,
            BigInteger sweptToDepositMinor,
            BigInteger buyerBalanceAfterMinor,
            BigInteger sellerBalanceAfterMinor,
            String currency,
            String custodyTxRef,
            boolean dryRun,
            String status,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static TokenisedAssetDvpSettleResponse from(CbdcTokenisedAssetDvpResult r) {
            return new TokenisedAssetDvpSettleResponse(
                    r.dvpOrderId(),
                    r.executionId(),
                    r.buyerWalletId(),
                    r.sellerWalletId(),
                    r.assetRegistryId(),
                    r.assetId(),
                    r.assetQuantityUnits(),
                    r.cashAmountMinor(),
                    r.sweptToDepositMinor(),
                    r.buyerBalanceAfterMinor(),
                    r.sellerBalanceAfterMinor(),
                    r.currency(),
                    r.custodyTxRef(),
                    r.dryRun(),
                    r.status(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record OpenTouristWalletRequest(
            @NotBlank @Size(max = 128) String walletId,
            @NotBlank @Size(max = 32) String lfiCode,
            @NotBlank @Pattern(regexp = "^[A-Z]{2,3}$") String passportCountry,
            @NotBlank @Size(min = 4, max = 64) String passportNumber,
            @Size(max = 128) String linkedDepositAccountId,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull Instant exitExpiresAt
    ) {
    }

    public record TouristWalletResponse(
            String walletId,
            String ownerSubject,
            String lfiCode,
            String passportCountry,
            String passportHash,
            String tier,
            String residencyStatus,
            String status,
            BigInteger balanceMinor,
            String currency,
            BigInteger maxHoldingMinor,
            BigInteger dailyCapMinor,
            Instant exitExpiresAt,
            BigInteger defundedMinor,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static TouristWalletResponse from(CbdcTouristWalletResult r) {
            return new TouristWalletResponse(
                    r.walletId(),
                    r.ownerSubject(),
                    r.lfiCode(),
                    r.passportCountry(),
                    r.passportHash(),
                    r.tier().name(),
                    r.residencyStatus(),
                    r.status().name(),
                    r.balanceMinor(),
                    r.currency(),
                    r.maxHoldingMinor(),
                    r.dailyCapMinor(),
                    r.exitExpiresAt(),
                    r.defundedMinor(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record TouristExitDefundRequest(
            @Size(max = 64) String exitBorderPort,
            @Size(max = 128) String redemptionAccountRef
    ) {
    }

    public record TouristExitDefundResponse(
            String walletId,
            String status,
            BigInteger defundedMinor,
            BigInteger balanceAfterMinor,
            String currency,
            String redemptionAccountRef,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static TouristExitDefundResponse from(CbdcTouristExitDefundResult r) {
            return new TouristExitDefundResponse(
                    r.walletId(),
                    r.status(),
                    r.defundedMinor(),
                    r.balanceAfterMinor(),
                    r.currency(),
                    r.redemptionAccountRef(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record PseudonymousPaymentRequest(
            @NotBlank @Size(min = 3, max = 128) String transferId,
            @NotBlank @Size(max = 128) String sourceWalletId,
            @NotBlank @Size(max = 128) String targetWalletId,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency
    ) {
    }

    public record PseudonymousPaymentResponse(
            String transferId,
            String executionId,
            String payerAlias,
            String payeeAlias,
            String disclosureLevel,
            boolean identityDisclosed,
            BigInteger smallValueThresholdMinor,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            BigInteger sourceBalanceAfterMinor,
            BigInteger targetBalanceAfterMinor,
            String currency,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant occurredAt
    ) {
        public static PseudonymousPaymentResponse from(CbdcPrivacyPaymentResult r) {
            return new PseudonymousPaymentResponse(
                    r.transferId(),
                    r.executionId(),
                    r.payerAlias(),
                    r.payeeAlias(),
                    r.disclosureLevel().name(),
                    r.identityDisclosed(),
                    r.smallValueThresholdMinor(),
                    r.amountMinor(),
                    r.sweptToDepositMinor(),
                    r.sourceBalanceAfterMinor(),
                    r.targetBalanceAfterMinor(),
                    r.currency(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.occurredAt()
            );
        }
    }

    public record PrivacyPaymentAuditResponse(
            String transferId,
            String payerAlias,
            String payeeAlias,
            String disclosureLevel,
            boolean identityDisclosed,
            String payerWalletId,
            String payeeWalletId,
            BigInteger amountMinor,
            String currency,
            BigInteger smallValueThresholdMinor,
            String traceparent,
            Instant occurredAt
    ) {
        public static PrivacyPaymentAuditResponse from(CbdcPrivacyPaymentRecord r) {
            return new PrivacyPaymentAuditResponse(
                    r.transferId(),
                    r.payerAlias(),
                    r.payeeAlias(),
                    r.disclosureLevel().name(),
                    r.identityDisclosed(),
                    r.regulatorPayerWalletId(),
                    r.regulatorPayeeWalletId(),
                    r.amountMinor(),
                    r.currency(),
                    r.smallValueThresholdMinor(),
                    r.traceparent(),
                    r.occurredAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record InterbankSettlementRequest(
            @NotBlank @Size(min = 3, max = 128) String settlementId,
            @NotBlank @Size(max = 128) String senderWalletId,
            @NotBlank @Size(max = 128) String receiverWalletId,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlement.SettlementWindow settlementWindow
    ) {
    }

    public record InterbankSettlementResponse(
            String settlementId,
            String executionId,
            String senderWalletId,
            String senderLfiCode,
            String receiverWalletId,
            String receiverLfiCode,
            String settlementWindow,
            String status,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            BigInteger senderBalanceAfterMinor,
            BigInteger receiverBalanceAfterMinor,
            String currency,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant settledAt
    ) {
        public static InterbankSettlementResponse from(
                com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlementResult r
        ) {
            return new InterbankSettlementResponse(
                    r.settlementId(),
                    r.executionId(),
                    r.senderWalletId(),
                    r.senderLfiCode(),
                    r.receiverWalletId(),
                    r.receiverLfiCode(),
                    r.settlementWindow().name(),
                    r.status().name(),
                    r.amountMinor(),
                    r.sweptToDepositMinor(),
                    r.senderBalanceAfterMinor(),
                    r.receiverBalanceAfterMinor(),
                    r.currency(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.settledAt()
            );
        }
    }

    public record SupervisoryObserverReportResponse(
            String reportId,
            String observerSubject,
            long totalWallets,
            long activeWallets,
            long frozenWallets,
            java.util.List<String> frozenWalletIds,
            BigInteger onlineCirculationMinor,
            BigInteger offlineFloatMinor,
            BigInteger totalCirculationMinor,
            BigInteger totalDailySpentMinor,
            long settledInterbankCount,
            long auditedDecisionCount,
            java.util.List<String> nearDailyLimitWalletIds,
            String auditId,
            String eventId,
            String traceparent,
            Instant observedAt
    ) {
        public static SupervisoryObserverReportResponse from(
                com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisoryReportResult r
        ) {
            return new SupervisoryObserverReportResponse(
                    r.reportId(),
                    r.observerSubject(),
                    r.totalWallets(),
                    r.activeWallets(),
                    r.frozenWallets(),
                    r.frozenWalletIds(),
                    r.onlineCirculationMinor(),
                    r.offlineFloatMinor(),
                    r.totalCirculationMinor(),
                    r.totalDailySpentMinor(),
                    r.settledInterbankCount(),
                    r.auditedDecisionCount(),
                    r.nearDailyLimitWalletIds(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.observedAt()
            );
        }

        public static SupervisoryObserverReportResponse fromSnapshot(
                com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisorySnapshot s,
                String observerSubject,
                String traceparent
        ) {
            return new SupervisoryObserverReportResponse(
                    s.reportId(),
                    observerSubject,
                    s.totalWallets(),
                    s.activeWallets(),
                    s.frozenWallets(),
                    s.frozenWalletIds(),
                    s.onlineCirculationMinor(),
                    s.offlineFloatMinor(),
                    s.totalCirculationMinor(),
                    s.totalDailySpentMinor(),
                    s.settledInterbankCount(),
                    s.auditedDecisionCount(),
                    s.nearDailyLimitWalletIds(),
                    null,
                    null,
                    traceparent,
                    s.observedAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record ShariaTransferRequest(
            @NotBlank @Size(min = 3, max = 128) String screeningId,
            @NotBlank @Size(max = 128) String senderWalletId,
            @NotBlank @Size(max = 128) String receiverWalletId,
            @NotBlank @Size(min = 2, max = 16) String mcc,
            @NotBlank @Size(min = 3, max = 64) String purposeCode,
            @NotNull @Positive BigInteger amountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency
    ) {
    }

    public record ShariaTransferResponse(
            String screeningId,
            String executionId,
            String senderWalletId,
            String receiverWalletId,
            String mcc,
            String purposeCode,
            String shariaBoardRuleId,
            String decision,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            BigInteger senderBalanceAfterMinor,
            BigInteger receiverBalanceAfterMinor,
            String currency,
            String auditId,
            String eventId,
            String traceparent,
            boolean idempotentReplay,
            Instant screenedAt
    ) {
        public static ShariaTransferResponse from(
                com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreeningResult r
        ) {
            return new ShariaTransferResponse(
                    r.screeningId(),
                    r.executionId(),
                    r.senderWalletId(),
                    r.receiverWalletId(),
                    r.mcc(),
                    r.purposeCode(),
                    r.shariaBoardRuleId(),
                    r.decision().name(),
                    r.amountMinor(),
                    r.sweptToDepositMinor(),
                    r.senderBalanceAfterMinor(),
                    r.receiverBalanceAfterMinor(),
                    r.currency(),
                    r.auditId(),
                    r.eventId(),
                    r.traceparent(),
                    r.idempotentReplay(),
                    r.screenedAt()
            );
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = false)
    public record UpsertShariaClassificationRequest(
            @NotBlank @Size(min = 2, max = 64) String merchantId,
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9]{2,16}$") String mcc,
            @NotBlank @Size(min = 3, max = 64) String purposeCode,
            @NotBlank @Size(min = 3, max = 128) String acquirerRef
    ) {
    }

    public record ShariaClassificationResponse(
            String walletId,
            String merchantId,
            String mcc,
            String purposeCode,
            String acquirerRef,
            String attestedBy,
            Instant updatedAt
    ) {
        public static ShariaClassificationResponse from(
                com.amanahfi.cbdc.journeys.domain.model.CbdcShariaMerchantClassification c
        ) {
            return new ShariaClassificationResponse(
                    c.walletId(),
                    c.merchantId(),
                    c.mcc(),
                    c.purposeCode(),
                    c.acquirerRef(),
                    c.attestedBy(),
                    c.updatedAt()
            );
        }
    }
}
