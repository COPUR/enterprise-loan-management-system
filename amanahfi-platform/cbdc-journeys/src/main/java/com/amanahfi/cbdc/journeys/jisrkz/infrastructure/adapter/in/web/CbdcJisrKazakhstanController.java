package com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.jisrkz.application.CbdcJisrKazakhstanSettlementService;
import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanSettlement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/cbdc/digital-dirham/jisr-kz")
public class CbdcJisrKazakhstanController {

    private final CbdcJisrKazakhstanSettlementService service;

    public CbdcJisrKazakhstanController(CbdcJisrKazakhstanSettlementService service) {
        this.service = service;
    }

    public record JisrKazakhstanSettleRequest(
            @NotBlank String corridorId,
            @NotBlank String leadParticipantCbCode,
            @NotBlank String participantBankCode,
            @NotBlank String sourceWalletId,
            @NotBlank String counterpartyWalletRef,
            @NotNull BigInteger sourceAmountMinor,
            @NotBlank String sourceCurrency,
            @NotBlank String targetCurrency
    ) {
    }

    public record JisrKazakhstanReviewRequest(
            @NotBlank String decision,
            String reason
    ) {
    }

    public record JisrKazakhstanSettlementResponse(
            String settlementId,
            String executionId,
            String corridorId,
            String leadParticipantCbCode,
            String participantBankCode,
            String sourceWalletId,
            String counterpartyWalletRef,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            BigInteger targetAmountMinor,
            String governanceStatus,
            String controlState,
            boolean dryRun,
            String jisrGatewayRef,
            String holdReason,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            String createdAt,
            String bookedAt,
            String settledAt,
            String reversedAt
    ) {
        public static JisrKazakhstanSettlementResponse from(
                CbdcJisrKazakhstanSettlement s,
                boolean replay
        ) {
            return new JisrKazakhstanSettlementResponse(
                    s.settlementId(),
                    s.executionId(),
                    s.corridorId(),
                    s.leadParticipantCbCode(),
                    s.participantBankCode(),
                    s.sourceWalletId(),
                    s.counterpartyWalletRef(),
                    s.sourceCurrency(),
                    s.targetCurrency(),
                    s.sourceAmountMinor(),
                    s.fxRateBps(),
                    s.targetAmountMinor(),
                    s.governanceStatus(),
                    s.controlState().name(),
                    s.dryRun(),
                    s.jisrGatewayRef(),
                    s.holdReason(),
                    s.auditId(),
                    s.traceparent(),
                    replay,
                    s.createdAt() == null ? null : s.createdAt().toString(),
                    s.bookedAt() == null ? null : s.bookedAt().toString(),
                    s.settledAt() == null ? null : s.settledAt().toString(),
                    s.reversedAt() == null ? null : s.reversedAt().toString()
            );
        }
    }

    public record JisrKazakhstanPageResponse(
            String corridorId,
            int limit,
            String nextCursorCreatedAt,
            String nextCursorSettlementId,
            List<JisrKazakhstanSettlementResponse> items
    ) {
    }

    @GetMapping("/corridor")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:jisr.kz.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<CbdcJisrKazakhstanSettlementService.CorridorGovernanceView> getCorridorGovernance(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(service.getCorridorGovernance());
    }

    @PostMapping("/settlements")
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:jisr.kz.settle')")
    public ResponseEntity<JisrKazakhstanSettlementResponse> initiateSettlement(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody JisrKazakhstanSettleRequest request
    ) throws CbdcJisrKazakhstanBusinessException {
        var outcome = service.initiateAndSettle(
                new CbdcJisrKazakhstanSettlementService.InitiateSettlementCommand(
                        idempotencyKey,
                        request.corridorId(),
                        request.leadParticipantCbCode(),
                        request.participantBankCode(),
                        request.sourceWalletId(),
                        request.counterpartyWalletRef(),
                        request.sourceAmountMinor(),
                        request.sourceCurrency(),
                        request.targetCurrency(),
                        requireSubject(principal),
                        traceparent
                )
        );
        HttpStatus status = outcome.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JisrKazakhstanSettlementResponse.from(outcome.settlement(), outcome.idempotentReplay()));
    }

    @PostMapping("/settlements/{settlementId}/review")
    @PreAuthorize("hasRole('cbdc-compliance-officer')")
    public ResponseEntity<JisrKazakhstanSettlementResponse> reviewSettlement(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable("settlementId") String settlementId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody JisrKazakhstanReviewRequest request
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcJisrKazakhstanSettlement reviewed = service.reviewHeldSettlement(
                new CbdcJisrKazakhstanSettlementService.ReviewSettlementCommand(
                        settlementId,
                        request.decision(),
                        request.reason(),
                        requireSubject(principal),
                        traceparent
                )
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JisrKazakhstanSettlementResponse.from(reviewed, false));
    }

    @GetMapping("/settlements/{settlementId}")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:jisr.kz.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<JisrKazakhstanSettlementResponse> getSettlement(
            @PathVariable("settlementId") String settlementId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) throws CbdcJisrKazakhstanBusinessException {
        CbdcJisrKazakhstanSettlement settlement = service.getSettlement(settlementId);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(JisrKazakhstanSettlementResponse.from(settlement, false));
    }

    @GetMapping("/settlements")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:jisr.kz.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<JisrKazakhstanPageResponse> listSettlements(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestParam(value = "corridorId", defaultValue = "UAE-KZ") String corridorId,
            @RequestParam(value = "cursorCreatedAt", required = false) Instant cursorCreatedAt,
            @RequestParam(value = "cursorSettlementId", required = false) String cursorSettlementId,
            @RequestParam(value = "limit", defaultValue = "20") int limit
    ) throws CbdcJisrKazakhstanBusinessException {
        int capped = Math.min(Math.max(limit, 1), 100);
        List<CbdcJisrKazakhstanSettlement> rows = service.listByCorridor(
                corridorId, cursorCreatedAt, cursorSettlementId, capped);
        String nextCreatedAt = rows.isEmpty() ? null : rows.getLast().createdAt().toString();
        String nextId = rows.isEmpty() ? null : rows.getLast().settlementId();
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(new JisrKazakhstanPageResponse(
                        corridorId,
                        capped,
                        nextCreatedAt,
                        nextId,
                        rows.stream().map(row -> JisrKazakhstanSettlementResponse.from(row, false)).toList()
                ));
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcJourneyDeniedException(401, "unauthorized", "Authenticated principal subject is required");
        }
        return principal.subject();
    }
}
