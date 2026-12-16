package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.application.CbdcJourneyService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineVoucher;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.G2pDisburseRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.G2pDisburseResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.InterbankSettlementRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.InterbankSettlementResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.IssueMerchantQrRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ShariaClassificationResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ShariaTransferRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ShariaTransferResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.SupervisoryObserverReportResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.UpsertShariaClassificationRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.MbridgeFxQuoteRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.MbridgeFxQuoteResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.MbridgePvpSettleRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.MbridgePvpSettleResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OpenTouristWalletRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.PrivacyPaymentAuditResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.PseudonymousPaymentRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.PseudonymousPaymentResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TokenisedAssetDvpSettleRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TokenisedAssetDvpSettleResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TokenisedDepositConvertRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TokenisedDepositConvertResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TouristExitDefundRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TouristExitDefundResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.TouristWalletResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.LockProgrammableEscrowRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ProgrammableEscrowResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ReleaseProgrammableEscrowRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.MerchantQrPaymentResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.MerchantQrResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OfflineDeviceResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OfflineProvisionResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.OfflineReconciliationResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.P2pTransferRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.P2pTransferResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.PayMerchantQrRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ProvisionOfflineBalanceRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ReconcileOfflineVoucherRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.RegisterOfflineDeviceRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletActionRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletFreezeDecisionResponse;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoles;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/cbdc/digital-dirham")
public class CbdcDigitalDirhamController {

    private final CbdcJourneyService journeyService;

    public CbdcDigitalDirhamController(CbdcJourneyService journeyService) {
        this.journeyService = journeyService;
    }

    @PostMapping("/transfer")
    @PreAuthorize("hasAnyAuthority('ROLE_wallet-owner', 'SCOPE_cbdc:wallet.transfer', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<P2pTransferResponse> transferP2p(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody P2pTransferRequest req
    ) {
        var result = journeyService.executeP2pTransfer(
                requireSubject(principal),
                req.sourceWalletId(),
                req.targetWalletId(),
                req.amountMinor(),
                req.currency(),
                req.transferId(),
                idempotencyKey,
                traceparent
        );
        var body = P2pTransferResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/transfer/" + result.transferId() + "/status"))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @GetMapping("/transfer/{transferId}/status")
    @PreAuthorize("hasAnyAuthority('ROLE_wallet-owner', 'ROLE_cbdc-operator', 'SCOPE_cbdc:wallet.transfer', 'SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<P2pTransferResponse> getTransferStatus(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String transferId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var result = journeyService.getP2pTransferResultFor(
                requireSubject(principal), requirePrincipal(principal).hasRole(CbdcRoles.CBDC_OPERATOR), transferId);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(P2pTransferResponse.from(result));
    }

    @PostMapping("/wallet/{walletId}/freeze")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:compliance.freeze')")
    public ResponseEntity<WalletFreezeDecisionResponse> freezeWallet(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody(required = false) WalletActionRequest req
    ) {
        String reason = (req == null || req.reason() == null || req.reason().isBlank())
                ? "COMPLIANCE_FREEZE"
                : req.reason();
        var result = journeyService.applyFreezeDecision(
                requireSubject(principal), walletId, "FREEZE", reason, idempotencyKey, traceparent);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletFreezeDecisionResponse.from(result));
    }

    @PostMapping("/wallet/{walletId}/unfreeze")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:compliance.freeze')")
    public ResponseEntity<WalletFreezeDecisionResponse> unfreezeWallet(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody(required = false) WalletActionRequest req
    ) {
        String reason = (req == null || req.reason() == null || req.reason().isBlank())
                ? "CLEARED_REVIEW"
                : req.reason();
        var result = journeyService.applyFreezeDecision(
                requireSubject(principal), walletId, "UNFREEZE", reason, idempotencyKey, traceparent);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(WalletFreezeDecisionResponse.from(result));
    }

    @PostMapping("/merchant-qr")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:merchant.qr', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<MerchantQrResponse> issueMerchantQr(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody IssueMerchantQrRequest req
    ) {
        var result = journeyService.issueMerchantQr(
                requireSubject(principal),
                req.merchantWalletId(),
                req.merchantId(),
                req.channel(),
                req.qrType(),
                req.amountMinor(),
                req.currency(),
                req.ttlSeconds(),
                idempotencyKey,
                traceparent
        );
        var body = MerchantQrResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/merchant-qr/" + result.qrId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @GetMapping("/merchant-qr/{qrId}")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'SCOPE_cbdc:merchant.qr', 'SCOPE_cbdc:wallet.read', 'SCOPE_cbdc:journey.read', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<MerchantQrResponse> getMerchantQr(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String qrId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var result = journeyService.getMerchantQrFor(
                requireSubject(principal), requirePrincipal(principal).hasRole(CbdcRoles.CBDC_OPERATOR), qrId);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(MerchantQrResponse.from(result));
    }

    @PostMapping("/merchant-qr/pay")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:wallet.transfer', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<MerchantQrPaymentResponse> payMerchantQr(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody PayMerchantQrRequest req
    ) {
        var result = journeyService.payMerchantQr(
                requireSubject(principal),
                req.sourceWalletId(),
                req.qrPayload(),
                req.amountMinor(),
                req.currency(),
                req.transferId(),
                idempotencyKey,
                traceparent
        );
        var body = MerchantQrPaymentResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/merchant-qr/" + result.qrId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/offline/devices")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:offline.sync', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<OfflineDeviceResponse> registerOfflineDevice(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody RegisterOfflineDeviceRequest req
    ) {
        var result = journeyService.registerOfflineDevice(
                requireSubject(principal),
                req.walletId(),
                req.deviceId(),
                req.publicKeyBase64(),
                idempotencyKey,
                traceparent
        );
        var body = OfflineDeviceResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/offline/devices/" + result.deviceId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/offline/provision")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:offline.sync', 'SCOPE_cbdc:wallet.transfer', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<OfflineProvisionResponse> provisionOfflineBalance(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody ProvisionOfflineBalanceRequest req
    ) {
        var result = journeyService.provisionOfflineBalance(
                requireSubject(principal),
                req.walletId(),
                req.amountMinor(),
                req.currency(),
                idempotencyKey,
                traceparent
        );
        var body = OfflineProvisionResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/offline/provision/" + result.executionId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/offline/reconcile")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:offline.sync', 'SCOPE_cbdc:wallet.transfer', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<OfflineReconciliationResponse> reconcileOfflineVoucher(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody ReconcileOfflineVoucherRequest req
    ) {
        var voucher = new CbdcOfflineVoucher(
                req.voucherId(),
                req.payerWalletId(),
                req.payeeWalletId(),
                req.deviceId(),
                req.counterNonce(),
                req.amountMinor(),
                req.currency(),
                req.prevVoucherHash(),
                req.signatureBase64(),
                req.issuedAt()
        );
        var result = journeyService.reconcileOfflineVoucher(
                requireSubject(principal),
                voucher,
                idempotencyKey,
                traceparent
        );
        var body = OfflineReconciliationResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/offline/reconcile/" + result.voucherId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/programmable/escrows")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:programmable.write', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<ProgrammableEscrowResponse> lockProgrammableEscrow(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody LockProgrammableEscrowRequest req
    ) {
        var result = journeyService.lockProgrammableEscrow(
                requireSubject(principal),
                req.sourceWalletId(),
                req.beneficiaryWalletId(),
                req.programKind(),
                req.conditionType(),
                req.allowedMerchantCategory(),
                req.amountMinor(),
                req.currency(),
                req.ttlSeconds(),
                idempotencyKey,
                traceparent
        );
        var body = ProgrammableEscrowResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/programmable/escrows/" + result.escrowId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/programmable/escrows/{escrowId}/release")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:programmable.write', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<ProgrammableEscrowResponse> releaseProgrammableEscrow(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String escrowId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody ReleaseProgrammableEscrowRequest req
    ) {
        var result = journeyService.releaseProgrammableEscrow(
                requireSubject(principal),
                escrowId,
                req.conditionMet(),
                req.merchantCategory(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(ProgrammableEscrowResponse.from(result));
    }

    @PostMapping("/programmable/escrows/{escrowId}/refund")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:programmable.write', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<ProgrammableEscrowResponse> refundProgrammableEscrow(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String escrowId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        var result = journeyService.refundProgrammableEscrow(
                requireSubject(principal),
                escrowId,
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(ProgrammableEscrowResponse.from(result));
    }

    @PostMapping("/g2p/disburse")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:g2p.disburse', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<G2pDisburseResponse> disburseG2p(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody G2pDisburseRequest req
    ) {
        var allocations = req.allocations().stream()
                .map(a -> new CbdcG2pDisbursement.Allocation(a.recipientWalletId(), a.amountMinor()))
                .toList();
        var result = journeyService.disburseG2pBatch(
                requireSubject(principal),
                req.sourceWalletId(),
                req.batchId(),
                req.programType(),
                req.currency(),
                allocations,
                idempotencyKey,
                traceparent
        );
        var body = G2pDisburseResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/g2p/disburse/" + result.batchId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/mbridge/fx-quotes")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:crossborder.pvp', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<MbridgeFxQuoteResponse> issueMbridgeFxQuote(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody MbridgeFxQuoteRequest req
    ) {
        var result = journeyService.issueMbridgeFxQuote(
                requireSubject(principal),
                req.walletId(),
                req.corridor(),
                req.sourceCurrency(),
                req.targetCurrency(),
                req.sourceAmountMinor(),
                req.ttlSeconds(),
                idempotencyKey,
                traceparent
        );
        var body = MbridgeFxQuoteResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/mbridge/fx-quotes/" + result.quoteId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/mbridge/pvp/settle")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:crossborder.pvp', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<MbridgePvpSettleResponse> settleMbridgePvp(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody MbridgePvpSettleRequest req
    ) {
        boolean sanctionsHit = Boolean.TRUE.equals(req.sanctionsHit());
        var result = journeyService.settleMbridgePvp(
                requireSubject(principal),
                req.quoteId(),
                req.sourceWalletId(),
                req.targetParticipantId(),
                sanctionsHit,
                idempotencyKey,
                traceparent
        );
        var body = MbridgePvpSettleResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/mbridge/pvp/settle/" + result.settlementId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/tokenised-deposits/convert")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:tokenised.deposit', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<TokenisedDepositConvertResponse> convertTokenisedDeposit(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody TokenisedDepositConvertRequest req
    ) {
        var result = journeyService.convertTokenisedDeposit(
                requireSubject(principal),
                req.walletId(),
                req.issuerBankCode(),
                req.direction(),
                req.currency(),
                req.amountMinor(),
                idempotencyKey,
                traceparent
        );
        var body = TokenisedDepositConvertResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/tokenised-deposits/" + result.conversionId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/dvp/settle")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:dvp.settle', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<TokenisedAssetDvpSettleResponse> settleTokenisedAssetDvp(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody TokenisedAssetDvpSettleRequest req
    ) {
        var result = journeyService.settleTokenisedAssetDvp(
                requireSubject(principal),
                req.dvpOrderId(),
                req.buyerWalletId(),
                req.sellerWalletId(),
                req.assetRegistryId(),
                req.assetId(),
                req.assetQuantityUnits(),
                req.cashAmountMinor(),
                req.currency(),
                Boolean.TRUE.equals(req.simulateDeliveryFailure()),
                idempotencyKey,
                traceparent
        );
        var body = TokenisedAssetDvpSettleResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/dvp/settle/" + result.dvpOrderId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/tourist-wallets")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.credit')")
    public ResponseEntity<TouristWalletResponse> openTouristWallet(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody OpenTouristWalletRequest req
    ) {
        var result = journeyService.openTouristWallet(
                requireSubject(principal),
                req.walletId(),
                req.lfiCode(),
                req.passportCountry(),
                req.passportNumber(),
                req.linkedDepositAccountId(),
                req.currency(),
                req.exitExpiresAt(),
                principal == null ? null : principal.kycStatus(),
                idempotencyKey,
                traceparent
        );
        var body = TouristWalletResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/tourist-wallets/" + result.walletId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/tourist-wallets/{walletId}/defund-exit")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.fund')")
    public ResponseEntity<TouristExitDefundResponse> defundTouristWalletOnExit(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody(required = false) TouristExitDefundRequest req
    ) {
        var result = journeyService.defundTouristWalletOnExit(
                requireSubject(principal),
                walletId,
                req == null ? null : req.exitBorderPort(),
                req == null ? null : req.redemptionAccountRef(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(TouristExitDefundResponse.from(result));
    }

    @PostMapping("/privacy/pseudonymous-pay")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.transfer')")
    public ResponseEntity<PseudonymousPaymentResponse> settlePseudonymousPayment(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody PseudonymousPaymentRequest req
    ) {
        var result = journeyService.settlePseudonymousPayment(
                requireSubject(principal),
                req.transferId(),
                req.sourceWalletId(),
                req.targetWalletId(),
                req.amountMinor(),
                req.currency(),
                idempotencyKey,
                traceparent
        );
        var body = PseudonymousPaymentResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/privacy/audit/" + result.transferId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @GetMapping("/privacy/audit/{transferId}")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'ROLE_cbdc-compliance-officer')")
    public ResponseEntity<PrivacyPaymentAuditResponse> inspectPrivacyPaymentAudit(
            @PathVariable String transferId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        var record = journeyService.inspectPrivacyPaymentAudit(transferId);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(PrivacyPaymentAuditResponse.from(record));
    }

    @PostMapping("/interbank/settle")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.transfer')")
    public ResponseEntity<InterbankSettlementResponse> settleInterbankCebm24x7(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody InterbankSettlementRequest req
    ) {
        var result = journeyService.settleInterbankCebm24x7(
                requireSubject(principal),
                req.settlementId(),
                req.senderWalletId(),
                req.receiverWalletId(),
                req.amountMinor(),
                req.currency(),
                req.settlementWindow(),
                idempotencyKey,
                traceparent
        );
        var body = InterbankSettlementResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/interbank/settle/" + result.settlementId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PostMapping("/supervisory/observer-report")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'ROLE_cbdc-compliance-officer')")
    public ResponseEntity<SupervisoryObserverReportResponse> captureSupervisoryReport(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        var result = journeyService.captureSupervisoryReport(
                requireSubject(principal),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/supervisory/observer-report/" + result.reportId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(SupervisoryObserverReportResponse.from(result));
    }

    @GetMapping("/supervisory/summary")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'ROLE_cbdc-compliance-officer')")
    public ResponseEntity<SupervisoryObserverReportResponse> inspectSupervisorySummary(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        var snapshot = journeyService.inspectSupervisorySummary();
        String normTrace = com.amanahfi.cbdc.journeys.domain.model.CbdcTraceparentSupport.normalizeOrGenerate(traceparent);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(SupervisoryObserverReportResponse.fromSnapshot(snapshot, requireSubject(principal), normTrace));
    }

    @PostMapping("/sharia/screen-transfer")
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:journey.execute', 'SCOPE_cbdc:wallet.transfer')")
    public ResponseEntity<ShariaTransferResponse> executeShariaCompliantTransfer(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody ShariaTransferRequest req
    ) {
        var result = journeyService.executeShariaCompliantTransfer(
                requireSubject(principal),
                req.screeningId(),
                req.senderWalletId(),
                req.receiverWalletId(),
                req.mcc(),
                req.purposeCode(),
                req.amountMinor(),
                req.currency(),
                idempotencyKey,
                traceparent
        );
        var body = ShariaTransferResponse.from(result);
        if (result.idempotentReplay()) {
            return ResponseEntity.ok()
                    .header("X-FAPI-Interaction-ID", interactionId)
                    .body(body);
        }
        return ResponseEntity.created(URI.create("/api/v1/cbdc/digital-dirham/sharia/screen-transfer/" + result.screeningId()))
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(body);
    }

    @PutMapping("/sharia/classifications/{walletId}")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'ROLE_cbdc-compliance-officer')")
    public ResponseEntity<ShariaClassificationResponse> upsertShariaClassification(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody UpsertShariaClassificationRequest req
    ) {
        var saved = journeyService.upsertShariaClassification(
                requireSubject(principal),
                walletId,
                req.merchantId(),
                req.mcc(),
                req.purposeCode(),
                req.acquirerRef(),
                idempotencyKey,
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(ShariaClassificationResponse.from(saved));
    }

    @GetMapping("/sharia/classifications/{walletId}")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'ROLE_cbdc-compliance-officer')")
    public ResponseEntity<ShariaClassificationResponse> getShariaClassification(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable String walletId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        requireSubject(principal);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(ShariaClassificationResponse.from(journeyService.getShariaClassification(walletId)));
    }

    private static VerifiedPrincipal requirePrincipal(VerifiedPrincipal principal) {
        requireSubject(principal);
        return principal;
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcJourneyException(401, "unauthorized", "Authenticated principal subject is required");
        }
        return principal.subject();
    }
}
