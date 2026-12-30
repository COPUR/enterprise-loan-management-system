package com.amanahfi.cbdc.journeys.timeout.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.timeout.application.CbdcSettlementTimeoutService;
import com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowReconciliationReport;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlement;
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
@RequestMapping("/api/v1/cbdc/digital-dirham/escrow-settlements")
public class CbdcSettlementTimeoutController {

    private final CbdcSettlementTimeoutService service;

    public CbdcSettlementTimeoutController(CbdcSettlementTimeoutService service) {
        this.service = service;
    }

    public record BookEscrowRequest(
            @NotBlank String sourceWalletId,
            @NotBlank String counterpartyRef,
            @NotNull BigInteger amountMinor,
            @NotBlank String currency,
            Long timeoutSeconds,
            Instant explicitTimeoutAt
    ) {
    }

    public record SweepBackRequest(String reason) {
    }

    public record EscrowSettlementResponse(
            String settlementId,
            String executionId,
            String sourceWalletId,
            String counterpartyRef,
            BigInteger amountMinor,
            String currency,
            String controlState,
            BigInteger sweptToWalletMinor,
            BigInteger sweptToDepositMinor,
            boolean reconciled,
            String reversalReason,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            String createdAt,
            String timeoutAt,
            String bookedAt,
            String settledAt,
            String sweptBackAt
    ) {
        public static EscrowSettlementResponse from(CbdcEscrowSettlement s, boolean replay) {
            return new EscrowSettlementResponse(
                    s.settlementId(),
                    s.executionId(),
                    s.sourceWalletId(),
                    s.counterpartyRef(),
                    s.amountMinor(),
                    s.currency(),
                    s.controlState().name(),
                    s.sweptToWalletMinor(),
                    s.sweptToDepositMinor(),
                    s.reconciled(),
                    s.reversalReason(),
                    s.auditId(),
                    s.traceparent(),
                    replay,
                    s.createdAt() == null ? null : s.createdAt().toString(),
                    s.timeoutAt() == null ? null : s.timeoutAt().toString(),
                    s.bookedAt() == null ? null : s.bookedAt().toString(),
                    s.settledAt() == null ? null : s.settledAt().toString(),
                    s.sweptBackAt() == null ? null : s.sweptBackAt().toString()
            );
        }
    }

    public record EscrowReconciliationResponse(
            String evaluatedAt,
            int sweptInRunCount,
            long totalCount,
            long activeBookedCount,
            long settledCount,
            long sweptBackCount,
            long expiredUnsweptCount,
            BigInteger totalEscrowMinor,
            BigInteger totalActiveBookedMinor,
            BigInteger totalSettledMinor,
            BigInteger totalSweptBackMinor,
            boolean balanced,
            String nextCursorCreatedAt,
            String nextCursorSettlementId,
            List<EscrowSettlementResponse> items
    ) {
        public static EscrowReconciliationResponse from(CbdcEscrowReconciliationReport r) {
            String nextCreatedAt = r.items().isEmpty() ? null : r.items().getLast().createdAt().toString();
            String nextId = r.items().isEmpty() ? null : r.items().getLast().settlementId();
            return new EscrowReconciliationResponse(
                    r.evaluatedAt().toString(),
                    r.sweptInRunCount(),
                    r.totalCount(),
                    r.activeBookedCount(),
                    r.settledCount(),
                    r.sweptBackCount(),
                    r.expiredUnsweptCount(),
                    r.totalEscrowMinor(),
                    r.totalActiveBookedMinor(),
                    r.totalSettledMinor(),
                    r.totalSweptBackMinor(),
                    r.balanced(),
                    nextCreatedAt,
                    nextId,
                    r.items().stream().map(item -> EscrowSettlementResponse.from(item, false)).toList()
            );
        }
    }

    @PostMapping
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:escrow.manage')")
    public ResponseEntity<EscrowSettlementResponse> bookEscrow(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody BookEscrowRequest request
    ) throws CbdcTimeoutSweepBusinessException {
        var outcome = service.initiateAndBookEscrow(
                new CbdcSettlementTimeoutService.BookEscrowCommand(
                        idempotencyKey,
                        request.sourceWalletId(),
                        request.counterpartyRef(),
                        request.amountMinor(),
                        request.currency(),
                        request.timeoutSeconds(),
                        request.explicitTimeoutAt(),
                        requireSubject(principal),
                        traceparent
                )
        );
        HttpStatus status = outcome.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(EscrowSettlementResponse.from(outcome.settlement(), outcome.idempotentReplay()));
    }

    @PostMapping("/{settlementId}/finalize")
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:escrow.manage')")
    public ResponseEntity<EscrowSettlementResponse> finalizeEscrow(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable("settlementId") String settlementId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent
    ) throws CbdcTimeoutSweepBusinessException {
        CbdcEscrowSettlement settled = service.finalizeSettlement(
                settlementId,
                requireSubject(principal),
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(EscrowSettlementResponse.from(settled, false));
    }

    @PostMapping("/{settlementId}/sweep-back")
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:escrow.sweep')")
    public ResponseEntity<EscrowSettlementResponse> sweepBackTimedOut(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable("settlementId") String settlementId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @RequestBody(required = false) SweepBackRequest request
    ) throws CbdcTimeoutSweepBusinessException {
        String reason = (request == null || request.reason() == null) ? null : request.reason();
        var outcome = service.sweepBackTimedOut(
                settlementId,
                reason,
                requireSubject(principal),
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(EscrowSettlementResponse.from(outcome.settlement(), outcome.idempotentReplay()));
    }

    @PostMapping("/reconcile")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:escrow.sweep') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<EscrowReconciliationResponse> sweepExpiredAndReconcile(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @RequestParam(value = "limit", defaultValue = "50") int limit
    ) throws CbdcTimeoutSweepBusinessException {
        CbdcEscrowReconciliationReport report = service.sweepExpiredAndReconcile(
                limit,
                requireSubject(principal),
                traceparent
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(EscrowReconciliationResponse.from(report));
    }

    @GetMapping("/reconciliation")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:escrow.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<EscrowReconciliationResponse> getReconciliation(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestParam(value = "cursorCreatedAt", required = false) Instant cursorCreatedAt,
            @RequestParam(value = "cursorSettlementId", required = false) String cursorSettlementId,
            @RequestParam(value = "limit", defaultValue = "50") int limit
    ) {
        CbdcEscrowReconciliationReport report = service.getReconciliationReport(
                cursorCreatedAt,
                cursorSettlementId,
                limit,
                0
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(EscrowReconciliationResponse.from(report));
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcJourneyDeniedException(401, "unauthorized", "Authenticated principal subject is required");
        }
        return principal.subject();
    }
}
