package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.application.CbdcJourneyService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.DashboardSummaryResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.P2pTransferRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.P2pTransferResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletActionRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.WalletFreezeDecisionResponse;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcRoles;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/cbdc/digital-dirham")
public class CbdcDigitalDirhamController {

    private final CbdcJourneyService journeyService;
    private final boolean dashboardEnabled;

    public CbdcDigitalDirhamController(
            CbdcJourneyService journeyService,
            @Value("${amanahfi.cbdc.journeys.dashboard.enabled:true}") boolean dashboardEnabled
    ) {
        this.journeyService = journeyService;
        this.dashboardEnabled = dashboardEnabled;
    }

    @GetMapping("/dashboard/summary")
    @PreAuthorize("hasAnyAuthority('ROLE_cbdc-operator', 'SCOPE_cbdc:journey.read', 'SCOPE_cbdc:compliance.freeze')")
    public ResponseEntity<DashboardSummaryResponse> getDashboardSummary(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        requireSubject(principal);
        var summary = journeyService.getDashboardSummary(dashboardEnabled);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(DashboardSummaryResponse.from(summary));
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
