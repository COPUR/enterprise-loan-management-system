package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.application.CbdcJisrSettlementService;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrSettlement;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJisrDtos.JisrBilateralLegDto;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJisrDtos.JisrReviewRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJisrDtos.JisrSettlementPageResponse;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJisrDtos.JisrSettlementRequest;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJisrDtos.JisrSettlementResponse;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/cbdc/digital-dirham/jisr/settlements")
public class CbdcJisrController {

    private final CbdcJisrSettlementService jisrService;

    public CbdcJisrController(CbdcJisrSettlementService jisrService) {
        this.jisrService = jisrService;
    }

    @PostMapping
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:jisr.settle', 'SCOPE_cbdc:journey.execute')")
    public ResponseEntity<JisrSettlementResponse> settle(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody JisrSettlementRequest request
    ) {
        CbdcJisrSettlementService.SettlementOutcome outcome = jisrService.settle(
                new CbdcJisrSettlementService.SettleCommand(
                        idempotencyKey,
                        request.corridorId(),
                        request.sourceWalletId(),
                        request.counterpartyCbCode(),
                        request.counterpartyWalletRef(),
                        request.sourceAmountMinor(),
                        request.sourceCurrency(),
                        request.targetCurrency(),
                        requireSubject(principal),
                        traceparent
                ));
        HttpStatus status = outcome.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(toResponse(outcome.settlement(), outcome.idempotentReplay()));
    }

    @PostMapping("/{settlementId}/review")
    @PreAuthorize("hasRole('cbdc-compliance-officer')")
    public ResponseEntity<JisrSettlementResponse> review(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable("settlementId") String settlementId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody JisrReviewRequest request
    ) {
        CbdcJisrSettlement updated = jisrService.review(
                new CbdcJisrSettlementService.ReviewCommand(
                        settlementId,
                        request.decision(),
                        request.reason(),
                        requireSubject(principal),
                        traceparent
                ));
        return ResponseEntity.ok(toResponse(updated, false));
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('SCOPE_cbdc:jisr.read', 'SCOPE_cbdc:journey.read', 'ROLE_cbdc-compliance-officer', 'ROLE_cbdc-operator')")
    public ResponseEntity<JisrSettlementPageResponse> listByCorridor(
            @RequestParam("corridorId") String corridorId,
            @RequestParam(value = "cursorCreatedAt", required = false) Instant cursorCreatedAt,
            @RequestParam(value = "cursorSettlementId", required = false) String cursorSettlementId,
            @RequestParam(value = "limit", defaultValue = "20") int limit
    ) {
        int capped = Math.min(Math.max(limit, 1), 100);
        List<CbdcJisrSettlement> rows = jisrService.listByCorridor(
                corridorId, cursorCreatedAt, cursorSettlementId, capped);
        String nextCreatedAt = rows.isEmpty() ? null : rows.getLast().createdAt().toString();
        String nextSettlementId = rows.isEmpty() ? null : rows.getLast().settlementId();
        return ResponseEntity.ok(new JisrSettlementPageResponse(
                corridorId,
                capped,
                nextCreatedAt,
                nextSettlementId,
                rows.stream().map(s -> toResponse(s, false)).toList()
        ));
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException(401, "unauthorized",
                    "Authenticated principal subject is required");
        }
        return principal.subject();
    }

    private static JisrSettlementResponse toResponse(CbdcJisrSettlement s, boolean idempotentReplay) {
        List<JisrBilateralLegDto> legs = s.legs().stream()
                .map(l -> new JisrBilateralLegDto(
                        l.legId(),
                        l.legSide().name(),
                        l.currency(),
                        l.amountMinor(),
                        l.legStatus().name(),
                        l.postedAt()))
                .toList();
        return new JisrSettlementResponse(
                s.settlementId(),
                s.executionId(),
                s.corridorId(),
                s.sourceWalletId(),
                s.counterpartyCbCode(),
                s.counterpartyWalletRef(),
                s.sourceCurrency(),
                s.targetCurrency(),
                s.sourceAmountMinor(),
                s.fxRateBps(),
                s.targetAmountMinor(),
                s.jisrTxRef(),
                s.dryRun(),
                s.status().name(),
                s.hitlChallengeId(),
                s.complianceHoldReason(),
                s.complianceDecidedBy(),
                s.complianceDecidedAt(),
                idempotentReplay,
                s.auditId(),
                s.eventId(),
                s.traceparent(),
                s.createdAt(),
                s.settledAt(),
                legs
        );
    }
}
