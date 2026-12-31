package com.amanahfi.cbdc.journeys.rtgs.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2JwtDpopVerifier.VerifiedPrincipal;
import com.amanahfi.cbdc.journeys.rtgs.application.CbdcMontranRtgsService;
import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;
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
@RequestMapping("/api/v1/cbdc/digital-dirham/montran-rtgs")
public class CbdcMontranRtgsController {

    private final CbdcMontranRtgsService service;

    public CbdcMontranRtgsController(CbdcMontranRtgsService service) {
        this.service = service;
    }

    public record RtgsInstructionRequest(
            @NotBlank String platformCode,
            @NotBlank String operationType,
            @NotBlank String lfiBicCode,
            @NotBlank String cbdcWalletId,
            @NotBlank String rtgsReserveAccountRef,
            @NotNull BigInteger amountMinor,
            @NotBlank String currency
    ) {
    }

    public record RtgsReviewRequest(
            @NotBlank String decision,
            String reason
    ) {
    }

    public record RtgsInstructionResponse(
            String instructionId,
            String executionId,
            String platformCode,
            String operationType,
            String lfiBicCode,
            String cbdcWalletId,
            String rtgsReserveAccountRef,
            String currency,
            BigInteger amountMinor,
            String readinessStatus,
            String controlState,
            boolean dryRun,
            String montranUetr,
            String iso20022MessageType,
            String holdReason,
            String auditId,
            String traceparent,
            boolean idempotentReplay,
            String createdAt,
            String bookedAt,
            String settledAt,
            String reversedAt
    ) {
        public static RtgsInstructionResponse from(CbdcRtgsInstruction i, boolean replay) {
            return new RtgsInstructionResponse(
                    i.instructionId(),
                    i.executionId(),
                    i.platformCode(),
                    i.operationType().name(),
                    i.lfiBicCode(),
                    i.cbdcWalletId(),
                    i.rtgsReserveAccountRef(),
                    i.currency(),
                    i.amountMinor(),
                    i.readinessStatus(),
                    i.controlState().name(),
                    i.dryRun(),
                    i.montranUetr(),
                    i.iso20022MessageType(),
                    i.holdReason(),
                    i.auditId(),
                    i.traceparent(),
                    replay,
                    i.createdAt() == null ? null : i.createdAt().toString(),
                    i.bookedAt() == null ? null : i.bookedAt().toString(),
                    i.settledAt() == null ? null : i.settledAt().toString(),
                    i.reversedAt() == null ? null : i.reversedAt().toString()
            );
        }
    }

    public record RtgsInstructionPageResponse(
            String platformCode,
            int limit,
            String nextCursorCreatedAt,
            String nextCursorInstructionId,
            List<RtgsInstructionResponse> items
    ) {
    }

    @GetMapping("/readiness")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:rtgs.montran.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<CbdcMontranRtgsService.RtgsReadinessView> getReadiness(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) {
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(service.getReadinessView());
    }

    @PostMapping("/instructions")
    @PreAuthorize("hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:rtgs.montran.execute')")
    public ResponseEntity<RtgsInstructionResponse> submitInstruction(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody RtgsInstructionRequest request
    ) throws CbdcRtgsBusinessException {
        var outcome = service.submitInstruction(
                new CbdcMontranRtgsService.SubmitRtgsInstructionCommand(
                        idempotencyKey,
                        request.platformCode(),
                        request.operationType(),
                        request.lfiBicCode(),
                        request.cbdcWalletId(),
                        request.rtgsReserveAccountRef(),
                        request.amountMinor(),
                        request.currency(),
                        requireSubject(principal),
                        traceparent
                )
        );
        HttpStatus status = outcome.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(RtgsInstructionResponse.from(outcome.instruction(), outcome.idempotentReplay()));
    }

    @PostMapping("/instructions/{instructionId}/review")
    @PreAuthorize("hasRole('cbdc-compliance-officer')")
    public ResponseEntity<RtgsInstructionResponse> reviewInstruction(
            @AuthenticationPrincipal VerifiedPrincipal principal,
            @PathVariable("instructionId") String instructionId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestHeader(value = "traceparent", required = false) String traceparent,
            @Valid @RequestBody RtgsReviewRequest request
    ) throws CbdcRtgsBusinessException {
        CbdcRtgsInstruction reviewed = service.reviewHeldInstruction(
                new CbdcMontranRtgsService.ReviewRtgsInstructionCommand(
                        instructionId,
                        request.decision(),
                        request.reason(),
                        requireSubject(principal),
                        traceparent
                )
        );
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(RtgsInstructionResponse.from(reviewed, false));
    }

    @GetMapping("/instructions/{instructionId}")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:rtgs.montran.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<RtgsInstructionResponse> getInstruction(
            @PathVariable("instructionId") String instructionId,
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId
    ) throws CbdcRtgsBusinessException {
        CbdcRtgsInstruction instruction = service.getInstruction(instructionId);
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(RtgsInstructionResponse.from(instruction, false));
    }

    @GetMapping("/instructions")
    @PreAuthorize("hasAuthority('SCOPE_cbdc:rtgs.montran.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')")
    public ResponseEntity<RtgsInstructionPageResponse> listInstructions(
            @RequestHeader("X-FAPI-Interaction-ID") String interactionId,
            @RequestParam(value = "platformCode", defaultValue = "CBUAE-MONTRAN-RTGS") String platformCode,
            @RequestParam(value = "cursorCreatedAt", required = false) Instant cursorCreatedAt,
            @RequestParam(value = "cursorInstructionId", required = false) String cursorInstructionId,
            @RequestParam(value = "limit", defaultValue = "20") int limit
    ) throws CbdcRtgsBusinessException {
        int capped = Math.min(Math.max(limit, 1), 100);
        List<CbdcRtgsInstruction> rows = service.listByPlatform(
                platformCode, cursorCreatedAt, cursorInstructionId, capped);
        String nextCreatedAt = rows.isEmpty() ? null : rows.getLast().createdAt().toString();
        String nextId = rows.isEmpty() ? null : rows.getLast().instructionId();
        return ResponseEntity.ok()
                .header("X-FAPI-Interaction-ID", interactionId)
                .body(new RtgsInstructionPageResponse(
                        platformCode,
                        capped,
                        nextCreatedAt,
                        nextId,
                        rows.stream().map(row -> RtgsInstructionResponse.from(row, false)).toList()
                ));
    }

    private static String requireSubject(VerifiedPrincipal principal) {
        if (principal == null || principal.subject() == null || principal.subject().isBlank()) {
            throw new CbdcJourneyDeniedException(401, "unauthorized", "Authenticated principal subject is required");
        }
        return principal.subject();
    }
}
