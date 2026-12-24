package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.application.CbdcJourneyService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.AuditDecisionResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.CbJ1OnboardingFundingRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.CbJ2PayRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.CbJ3DisbursementRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.CbJ4CrossBorderPvpRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.CreateDepositAccountRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.CreateJourneyMandateRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.DepositAccountResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.FreezeDecisionRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.FundWalletFromDepositRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.HitlChallengeResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.IncomingTransferRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.IncomingTransferResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.JourneyExecutionResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.JourneyMandateResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.KycRecordResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.LedgerEntryResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.LedgerWalletResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OpenWalletRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OutboxEventResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OutboxRelayResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ResolveHitlRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.RevokeJourneyMandateRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.SweepLedgerEntryResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.SweepWalletRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TierLimitsConfigResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.UpgradeWalletTierRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.UpsertKycRecordRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletFreezeDecisionResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletFundingResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletRegistrationResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletSweepResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletTierUpgradeResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.messaging.KafkaCbdcJourneyOutboxRelay;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/cbdc/journeys")
public class CbdcJourneysController {

    private final CbdcJourneyService journeyService;
    private final KafkaCbdcJourneyOutboxRelay outboxRelay;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CbdcJourneysController(
            CbdcJourneyService journeyService,
            KafkaCbdcJourneyOutboxRelay outboxRelay,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.journeyService = journeyService;
        this.outboxRelay = outboxRelay;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @PostMapping("/mandates")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:mandate.write')")
    public ResponseEntity<JourneyMandateResponse> createMandate(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody CreateJourneyMandateRequest req
    ) {
        String callerSubject = requireSubject(principal);
        Set<CbdcJourneyCode> journeys = req.allowedJourneys().stream()
                .map(CbdcJourneyCode::fromWireCode)
                .collect(Collectors.toSet());
        var mandate = journeyService.createMandate(
                callerSubject,
                req.agentId(),
                req.holderWalletId(),
                req.currency(),
                req.perTxCapMinor(),
                req.dailyCapMinor(),
                req.hitlThresholdMinor(),
                journeys,
                req.allowedCounterparties(),
                req.allowedCorridors(),
                req.expiresAt(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyMandateResponse.from(mandate, Instant.now(clock)));
    }

    @GetMapping("/mandates/{mandateId}")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:mandate.read', 'SCOPE_cbdc:mandate.write')")
    public ResponseEntity<JourneyMandateResponse> getMandate(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String mandateId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var mandate = journeyService.getMandate(mandateId, requireSubject(principal));
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyMandateResponse.from(mandate, Instant.now(clock)));
    }

    @PostMapping("/mandates/{mandateId}/revoke")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:mandate.write')")
    public ResponseEntity<JourneyMandateResponse> revokeMandate(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String mandateId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody RevokeJourneyMandateRequest req
    ) {
        var mandate = journeyService.revokeMandate(mandateId, requireSubject(principal), req.reason(), idempotencyKey, traceparent);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyMandateResponse.from(mandate, Instant.now(clock)));
    }

    @PostMapping("/hitl/{challengeId}/resolve")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.hitl')")
    public ResponseEntity<HitlChallengeResponse> resolveHitl(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String challengeId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody ResolveHitlRequest req
    ) {
        var resolved = journeyService.resolveHitl(
                challengeId, requireSubject(principal), Boolean.TRUE.equals(req.approve()), req.note(), idempotencyKey, traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(HitlChallengeResponse.from(resolved));
    }

    @PostMapping("/cb-j1/onboarding-funding")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.execute')")
    public ResponseEntity<JourneyExecutionResponse> executeCbJ1(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody CbJ1OnboardingFundingRequest req
    ) {
        var result = journeyService.executeCbJ1OnboardingFunding(
                requireSubject(principal),
                req.mandateId(),
                req.walletId(),
                req.lfiCode(),
                req.linkedDepositAccountId(),
                req.tier(),
                req.currency(),
                req.initialFundMinor(),
                principal.kycStatus(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyExecutionResponse.from(result));
    }

    @PostMapping("/cb-j2/pay")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.execute')")
    public ResponseEntity<JourneyExecutionResponse> executeCbJ2(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody CbJ2PayRequest req
    ) {
        var result = journeyService.executeCbJ2Pay(
                requireSubject(principal),
                req.mandateId(),
                req.sourceWalletId(),
                req.targetId(),
                req.rail(),
                req.amountMinor(),
                req.currency(),
                req.hitlChallengeId(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyExecutionResponse.from(result));
    }

    @PostMapping("/cb-j3/disbursements")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.execute')")
    public ResponseEntity<JourneyExecutionResponse> executeCbJ3(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody CbJ3DisbursementRequest req
    ) {
        var result = journeyService.executeCbJ3Disbursement(
                requireSubject(principal),
                req.mandateId(),
                req.sourceWalletId(),
                req.mode(),
                req.recipientWalletIds(),
                req.perRecipientMinor(),
                req.currency(),
                Boolean.TRUE.equals(req.conditionMet()),
                req.hitlChallengeId(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyExecutionResponse.from(result));
    }

    @PostMapping("/cb-j4/cross-border-pvp")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.execute')")
    public ResponseEntity<JourneyExecutionResponse> executeCbJ4(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody CbJ4CrossBorderPvpRequest req
    ) {
        var result = journeyService.executeCbJ4CrossBorderPvp(
                requireSubject(principal),
                req.mandateId(),
                req.sourceWalletId(),
                req.counterpartyId(),
                req.sourceCurrency(),
                req.targetCurrency(),
                req.sourceAmountMinor(),
                req.fxRateBps(),
                req.corridor(),
                req.hitlChallengeId(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JourneyExecutionResponse.from(result));
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcJourneyException(401, "unauthenticated", "Authenticated principal subject is required");
        }
        return principal.subject().trim();
    }

    @PutMapping("/kyc-records/{subject}")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:kyc.write')")
    public ResponseEntity<KycRecordResponse> upsertKycRecord(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String subject,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody UpsertKycRecordRequest req
    ) {
        var saved = journeyService.upsertKycRecord(
                requireSubject(principal),
                subject,
                req.status(),
                req.verificationRef(),
                req.passportCountry(),
                req.passportNumber(),
                req.passportHash(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(KycRecordResponse.from(saved));
    }

    @GetMapping("/kyc-records/{subject}")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:kyc.read', 'SCOPE_cbdc:kyc.write')")
    public ResponseEntity<KycRecordResponse> getKycRecord(
            @PathVariable String subject,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(KycRecordResponse.from(journeyService.getKycRecord(subject)));
    }

    @GetMapping("/config/tier-limits")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:wallet.fund')")
    public ResponseEntity<TierLimitsConfigResponse> getTierLimits(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(TierLimitsConfigResponse.from(journeyService.getTierLimitsProperties()));
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:wallet.fund')")
    public ResponseEntity<DepositAccountResponse> registerDeposit(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @Valid @RequestBody CreateDepositAccountRequest req
    ) {
        var deposit = journeyService.registerDepositAccount(
                req.depositAccountId(),
                req.lfiCode(),
                req.currency(),
                req.initialBalanceMinor(),
                idempotencyKey,
                requireSubject(principal)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(DepositAccountResponse.from(deposit));
    }

    @GetMapping("/deposits/{depositAccountId}")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:wallet.fund', 'SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<DepositAccountResponse> getDeposit(
            @PathVariable String depositAccountId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(DepositAccountResponse.from(journeyService.getDepositAccount(depositAccountId)));
    }

    @PostMapping("/wallets")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.execute')")
    public ResponseEntity<WalletRegistrationResponse> openWallet(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody OpenWalletRequest req
    ) {
        var wallet = journeyService.openWallet(
                requireSubject(principal),
                req.mandateId(),
                req.walletId(),
                req.lfiCode(),
                req.linkedDepositAccountId(),
                req.tier(),
                req.currency(),
                principal.kycStatus(),
                idempotencyKey,
                traceparent
        );
        var limit = journeyService.getTierLimitsProperties().limitFor(wallet.getTier());
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletRegistrationResponse.from(wallet, limit));
    }

    @PostMapping("/wallets/{walletId}/incoming-transfers")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:wallet.credit')")
    public ResponseEntity<IncomingTransferResponse> receiveIncomingTransfer(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody IncomingTransferRequest req
    ) {
        var result = journeyService.receiveIncomingTransferWithSweep(
                requireSubject(principal),
                walletId,
                req.transferId(),
                req.amountMinor(),
                req.currency(),
                req.senderRef(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(IncomingTransferResponse.from(result));
    }

    @PostMapping("/wallets/{walletId}/freeze-decisions")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:compliance.freeze')")
    public ResponseEntity<WalletFreezeDecisionResponse> applyFreezeDecision(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody FreezeDecisionRequest req
    ) {
        var result = journeyService.applyFreezeDecision(
                requireSubject(principal),
                walletId,
                req.decision(),
                req.reason(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletFreezeDecisionResponse.from(result));
    }

    @GetMapping("/wallets/{walletId}/sweep-ledger")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:wallet.credit', 'SCOPE_cbdc:wallet.fund', 'SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<List<SweepLedgerEntryResponse>> getSweepLedger(
            @PathVariable String walletId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(journeyService.listSweepLedger(walletId).stream().map(SweepLedgerEntryResponse::from).toList());
    }

    @PostMapping("/wallets/{walletId}/fund")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:wallet.fund')")
    public ResponseEntity<WalletFundingResponse> fundWalletFromDeposit(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody FundWalletFromDepositRequest req
    ) {
        var result = journeyService.fundWalletFromDeposit(
                requireSubject(principal),
                req.mandateId(),
                walletId,
                req.depositAccountId(),
                req.amountMinor(),
                req.currency(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletFundingResponse.from(result));
    }

    @PutMapping("/wallets/{walletId}/tier")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:kyc.write')")
    public ResponseEntity<WalletTierUpgradeResponse> upgradeWalletTier(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody UpgradeWalletTierRequest req
    ) {
        var result = journeyService.upgradeWalletTier(
                requireSubject(principal),
                principal.kycStatus(),
                walletId,
                req.targetTier(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletTierUpgradeResponse.from(result));
    }

    @PostMapping("/wallets/{walletId}/sweep")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.fund')")
    public ResponseEntity<WalletSweepResponse> sweepWalletToDeposit(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody(required = false) SweepWalletRequest req
    ) {
        var result = journeyService.sweepWalletToLinkedDeposit(
                requireSubject(principal),
                walletId,
                req == null ? null : req.retainCapMinor(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletSweepResponse.from(result));
    }

    @GetMapping("/wallets/{walletId}/ledger")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:wallet.fund', 'SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<List<LedgerEntryResponse>> getWalletLedger(
            @PathVariable String walletId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(journeyService.listWalletLedger(walletId).stream().map(LedgerEntryResponse::from).toList());
    }

    @GetMapping("/wallets/{walletId}")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:wallet.fund')")
    public ResponseEntity<LedgerWalletResponse> getWallet(
            @PathVariable String walletId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var wallet = journeyService.getWallet(walletId);
        var limit = journeyService.getTierLimitsProperties().limitFor(wallet.getTier());
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(LedgerWalletResponse.from(wallet, limit));
    }

    @GetMapping("/audit")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:compliance.freeze')")
    public ResponseEntity<List<AuditDecisionResponse>> listAudits(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(journeyService.listAudits().stream().map(AuditDecisionResponse::from).toList());
    }

    @GetMapping("/outbox")
    @PreAuthorize("hasAuthority('ROLE_cbdc-operator')")
    public ResponseEntity<List<OutboxEventResponse>> listOutbox(
            @RequestParam(required = false) String topic,
            @RequestParam(required = false) String ceType,
            @RequestParam(required = false) String transferId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var events = journeyService.listOutboxEvents(topic, ceType, transferId).stream()
                .map(e -> OutboxEventResponse.from(e, objectMapper))
                .toList();
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(events);
    }

    @PostMapping("/outbox/relay")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:journey.execute')")
    public ResponseEntity<OutboxRelayResponse> relayOutbox(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var summary = outboxRelay.relayPending();
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(new OutboxRelayResponse(summary.publishedCount(), summary.failedCount()));
    }
}
