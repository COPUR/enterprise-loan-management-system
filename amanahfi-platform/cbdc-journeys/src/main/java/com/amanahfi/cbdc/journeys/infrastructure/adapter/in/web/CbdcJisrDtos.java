package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

public final class CbdcJisrDtos {

    private CbdcJisrDtos() {
    }

    public record JisrSettlementRequest(
            @NotBlank String corridorId,
            @NotBlank String sourceWalletId,
            @NotBlank String counterpartyCbCode,
            @NotBlank String counterpartyWalletRef,
            @NotNull @Positive BigInteger sourceAmountMinor,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String sourceCurrency,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String targetCurrency
    ) {
    }

    public record JisrReviewRequest(
            @NotBlank @Pattern(regexp = "^(APPROVE|REJECT)$") String decision,
            @NotBlank String reason
    ) {
    }

    public record JisrBilateralLegDto(
            String legId,
            String legSide,
            String currency,
            BigInteger amountMinor,
            String legStatus,
            Instant postedAt
    ) {
    }

    public record JisrSettlementResponse(
            String settlementId,
            String executionId,
            String corridorId,
            String sourceWalletId,
            String counterpartyCbCode,
            String counterpartyWalletRef,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            BigInteger targetAmountMinor,
            String jisrTxRef,
            boolean dryRun,
            String status,
            String hitlChallengeId,
            String complianceHoldReason,
            String complianceDecidedBy,
            Instant complianceDecidedAt,
            boolean idempotentReplay,
            String auditId,
            String eventId,
            String traceparent,
            Instant createdAt,
            Instant settledAt,
            List<JisrBilateralLegDto> legs
    ) {
    }

    public record JisrSettlementPageResponse(
            String corridorId,
            int limit,
            String nextCursorCreatedAt,
            String nextCursorSettlementId,
            List<JisrSettlementResponse> items
    ) {
    }
}
