package com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.indiabridge.application.CbdcIndiaBridgeSettlementService;
import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeFxQuote;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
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
@RequestMapping("/api/v1/cbdc/digital-dirham/india-bridge")
public class CbdcIndiaBridgeController {

    private final CbdcIndiaBridgeSettlementService service;

    public CbdcIndiaBridgeController(CbdcIndiaBridgeSettlementService service) {
        this.service = service;
    }

    public record IndiaBridgeQuoteRequest(
            @NotBlank String corridorId,
            @NotNull BigInteger sourceAmountMinor,
            @NotBlank String sourceCurrency,
            @NotBlank String targetCurrency
    ) {
    }

    public record IndiaBridgeQuoteResponse(
            String quoteId,
            String corridorId,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            BigInteger targetAmountMinor,
            String quotedAt,
            String expiresAt
    ) {
        public static IndiaBridgeQuoteResponse from(CbdcIndiaBridgeFxQuote q) {
            return new IndiaBridgeQuoteResponse(
                    q.quoteId(),
                    q.corridorId(),
                    q.sourceCurrency(),
                    q.targetCurrency(),
                    q.sourceAmountMinor(),
                    q.fxRateBps(),
                    q.targetAmountMinor(),
                    q.quotedAt().toString(),
                    q.expiresAt().toString()
            );
        }
    }

    public record IndiaBridgeSettleRequest(
            @NotBlank String corridorId,
            @NotBlank String partnerCentralBankCode,
            @NotBlank String participantBankCode,
            @NotBlank String sourceWalletId,
            @NotBlank String counterpartyDigitalRupeeRef,
            @NotNull BigInteger sourceAmountMinor,
            @NotBlank String sourceCurrency,
            @NotBlank String targetCurrency,
            String quoteId,
            Long quotedFxRateBps,
            Instant quoteExpiresAt
    ) {
    }

    public record IndiaBridgeReviewRequest(
            @NotBlank String decision,
            String reason
    ) {
    }

    public record IndiaBridgeSettlementResponse(
            String settlementId,
            String executionId,
            String corridorId,
            String partnerCentralBankCode,
            String participantBankCode,
            String sourceWalletId,
            String counterpartyDigitalRupeeRef,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            String quoteId,
            long fxRateBps,
            BigInteger targetAmountMinor,
            String complianceScreeningStatus,
            String pocStatus,
            String controlState,
            boolean dryRun,
            String rbiBridgeRef,
            String holdReason,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            String createdAt,
            String bookedAt,
            String settledAt,
            String reversedAt
    ) {
        public static IndiaBridgeSettlementResponse from(
                CbdcIndiaBridgeSettlement s,
                boolean replay
        ) {
            return new IndiaBridgeSettlementResponse(
                    s.settlementId(),
                    s.executionId(),
                    s.corridorId(),
                    s.partnerCentralBankCode(),
                    s.participantBankCode(),
                    s.sourceWalletId(),
                    s.counterpartyDigitalRupeeRef(),
                    s.sourceCurrency(),
                    s.targetCurrency(),
                    s.sourceAmountMinor(),
                    s.quoteId(),
                    s.fxRateBps(),
                    s.targetAmountMinor(),
                    s.complianceScreeningStatus(),
                    s.pocStatus(),
                    s.controlState().name(),
                    s.dryRun(),
                    s.rbiBridgeRef(),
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

    public record IndiaBridgePageResponse(
            String corridorId,
            int limit,
            String nextCursorCreatedAt,
            String nextCursorSettlementId,
            List<IndiaBridgeSettlementResponse> items
    ) {
    }

    @GetMapping("/corridor")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:india.bridge.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<CbdcIndiaBridgeSettlementService.CorridorPocView> getCorridorModel(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(service.getCorridorModel());
    }

    @PostMapping("/quotes")
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:india.bridge.settle')")
    public ResponseEntity<IndiaBridgeQuoteResponse> requestFxQuote(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody IndiaBridgeQuoteRequest request
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcIndiaBridgeFxQuote quote = service.requestFxQuote(
                new CbdcIndiaBridgeSettlementService.RequestQuoteCommand(
                        request.corridorId(),
                        request.sourceAmountMinor(),
                        request.sourceCurrency(),
                        request.targetCurrency(),
                        requireSubject(principal),
                        traceparent
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(IndiaBridgeQuoteResponse.from(quote));
    }

    @PostMapping("/settlements")
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:india.bridge.settle')")
    public ResponseEntity<IndiaBridgeSettlementResponse> initiateSettlement(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody IndiaBridgeSettleRequest request
    ) throws CbdcIndiaBridgeBusinessException {
        var outcome = service.initiateAndSettle(
                new CbdcIndiaBridgeSettlementService.InitiateSettlementCommand(
                        idempotencyKey,
                        request.corridorId(),
                        request.partnerCentralBankCode(),
                        request.participantBankCode(),
                        request.sourceWalletId(),
                        request.counterpartyDigitalRupeeRef(),
                        request.sourceAmountMinor(),
                        request.sourceCurrency(),
                        request.targetCurrency(),
                        request.quoteId(),
                        request.quotedFxRateBps(),
                        request.quoteExpiresAt(),
                        requireSubject(principal),
                        traceparent
                )
        );
        HttpStatus status = outcome.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(IndiaBridgeSettlementResponse.from(outcome.settlement(), outcome.idempotentReplay()));
    }

    @PostMapping("/settlements/{settlementId}/review")
    @PreAuthorize("hasRole('cbdc-compliance-officer')")
    public ResponseEntity<IndiaBridgeSettlementResponse> reviewSettlement(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable("settlementId") String settlementId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody IndiaBridgeReviewRequest request
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcIndiaBridgeSettlement reviewed = service.reviewHeldSettlement(
                new CbdcIndiaBridgeSettlementService.ReviewSettlementCommand(
                        settlementId,
                        request.decision(),
                        request.reason(),
                        requireSubject(principal),
                        traceparent
                )
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(IndiaBridgeSettlementResponse.from(reviewed, false));
    }

    @GetMapping("/settlements/{settlementId}")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:india.bridge.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<IndiaBridgeSettlementResponse> getSettlement(
            @PathVariable("settlementId") String settlementId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) throws CbdcIndiaBridgeBusinessException {
        CbdcIndiaBridgeSettlement settlement = service.getSettlement(settlementId);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(IndiaBridgeSettlementResponse.from(settlement, false));
    }

    @GetMapping("/settlements")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:india.bridge.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<IndiaBridgePageResponse> listSettlements(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestParam(value = "corridorId", defaultValue = "UAE-IN") String corridorId,
            @RequestParam(value = "cursorCreatedAt", required = false) Instant cursorCreatedAt,
            @RequestParam(value = "cursorSettlementId", required = false) String cursorSettlementId,
            @RequestParam(value = "limit", defaultValue = "20") int limit
    ) throws CbdcIndiaBridgeBusinessException {
        int capped = Math.min(Math.max(limit, 1), 100);
        List<CbdcIndiaBridgeSettlement> rows = service.listByCorridor(
                corridorId, cursorCreatedAt, cursorSettlementId, capped);
        String nextCreatedAt = rows.isEmpty() ? null : rows.getLast().createdAt().toString();
        String nextId = rows.isEmpty() ? null : rows.getLast().settlementId();
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(new IndiaBridgePageResponse(
                        corridorId,
                        capped,
                        nextCreatedAt,
                        nextId,
                        rows.stream().map(row -> IndiaBridgeSettlementResponse.from(row, false)).toList()
                ));
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcJourneyDeniedException(401, "unauthorized", "Authenticated principal subject is required");
        }
        return principal.subject();
    }
}
