package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Programmable CBDC lock contract supporting conditional release, escrow, and category-restricted prepaid vouchers (CB-07).
 */
public class CbdcProgrammableEscrow {

    public enum ProgramKind {
        ESCROW,
        CONDITIONAL_RELEASE,
        PREPAID_VOUCHER
    }

    public enum Status {
        LOCKED,
        RELEASED,
        REFUNDED
    }

    private final String escrowId;
    private final String sourceWalletId;
    private final String beneficiaryWalletId;
    private final ProgramKind programKind;
    private final String conditionType;
    private final String allowedMerchantCategory;
    private final BigInteger amountMinor;
    private final String currency;
    private Status status;
    private final Instant createdAt;
    private final Instant expiresAt;
    private Instant settledAt;
    private final Long version;

    public CbdcProgrammableEscrow(
            String escrowId,
            String sourceWalletId,
            String beneficiaryWalletId,
            ProgramKind programKind,
            String conditionType,
            String allowedMerchantCategory,
            BigInteger amountMinor,
            String currency,
            Status status,
            Instant createdAt,
            Instant expiresAt,
            Instant settledAt,
            Long version
    ) {
        this.escrowId = escrowId;
        this.sourceWalletId = sourceWalletId;
        this.beneficiaryWalletId = beneficiaryWalletId;
        this.programKind = programKind;
        this.conditionType = conditionType;
        this.allowedMerchantCategory = allowedMerchantCategory;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.settledAt = settledAt;
        this.version = version;
    }

    public static CbdcProgrammableEscrow createLocked(
            String escrowId,
            String sourceWalletId,
            String beneficiaryWalletId,
            ProgramKind programKind,
            String conditionType,
            String allowedMerchantCategory,
            BigInteger amountMinor,
            String currency,
            Instant createdAt,
            Instant expiresAt
    ) {
        if (escrowId == null || escrowId.isBlank() || escrowId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "escrowId is required (max 128 chars)");
        }
        if (sourceWalletId == null || sourceWalletId.isBlank() || beneficiaryWalletId == null || beneficiaryWalletId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "sourceWalletId and beneficiaryWalletId are required");
        }
        String normSource = sourceWalletId.trim();
        String normBen = beneficiaryWalletId.trim();
        if (normSource.equals(normBen)) {
            throw new CbdcJourneyDeniedException(422, "self_transfer_not_allowed",
                    "Source wallet and beneficiary wallet cannot be the same: " + normSource);
        }
        if (programKind == null || conditionType == null || conditionType.isBlank() || conditionType.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "programKind and conditionType (max 128 chars) are required");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Escrow amountMinor must be positive");
        }
        if (currency == null || !currency.trim().matches("^[A-Za-z]{3}$")) {
            throw new CbdcJourneyException(400, "invalid_request", "currency must be an ISO-4217 3-letter code");
        }
        if (createdAt == null || expiresAt == null || !expiresAt.isAfter(createdAt)) {
            throw new CbdcJourneyException(400, "invalid_request", "expiresAt must be after createdAt");
        }
        String normCategory = (allowedMerchantCategory == null || allowedMerchantCategory.isBlank())
                ? null : allowedMerchantCategory.trim().toUpperCase();
        if (normCategory != null && normCategory.length() > 64) {
            throw new CbdcJourneyException(400, "invalid_request", "allowedMerchantCategory max 64 chars");
        }
        if (programKind == ProgramKind.PREPAID_VOUCHER && normCategory == null) {
            throw new CbdcJourneyException(400, "invalid_request", "allowedMerchantCategory is required for PREPAID_VOUCHER");
        }
        return new CbdcProgrammableEscrow(
                escrowId.trim(),
                normSource,
                normBen,
                programKind,
                conditionType.trim(),
                normCategory,
                amountMinor,
                currency.trim().toUpperCase(),
                Status.LOCKED,
                createdAt,
                expiresAt,
                null,
                null
        );
    }

    public void release(boolean conditionMet, String merchantCategory, Instant now) {
        if (status != Status.LOCKED) {
            throw new CbdcJourneyException(409, "escrow_already_settled",
                    "Programmable escrow is already " + status.name() + ": " + escrowId);
        }
        if (now == null || !now.isBefore(expiresAt)) {
            throw new CbdcJourneyDeniedException(422, "escrow_expired",
                    "Programmable escrow expired at " + expiresAt + ": " + escrowId);
        }
        if (!conditionMet) {
            throw new CbdcJourneyDeniedException(422, "escrow_condition_not_met",
                    "Oracle condition '" + conditionType + "' not satisfied for " + escrowId);
        }
        if (allowedMerchantCategory != null) {
            if (merchantCategory == null || !allowedMerchantCategory.equalsIgnoreCase(merchantCategory.trim())) {
                throw new CbdcJourneyDeniedException(422, "voucher_category_mismatch",
                        "Prepaid voucher category restricted to " + allowedMerchantCategory);
            }
        }
        this.status = Status.RELEASED;
        this.settledAt = now;
    }

    public void refund(Instant now) {
        if (status != Status.LOCKED) {
            throw new CbdcJourneyException(409, "escrow_already_settled",
                    "Programmable escrow is already " + status.name() + ": " + escrowId);
        }
        this.status = Status.REFUNDED;
        this.settledAt = now;
    }

    public String getEscrowId() { return escrowId; }
    public String getSourceWalletId() { return sourceWalletId; }
    public String getBeneficiaryWalletId() { return beneficiaryWalletId; }
    public ProgramKind getProgramKind() { return programKind; }
    public String getConditionType() { return conditionType; }
    public String getAllowedMerchantCategory() { return allowedMerchantCategory; }
    public BigInteger getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getSettledAt() { return settledAt; }
    public Long getVersion() { return version; }
}
