package com.bank.loan.application.dto;

import com.bank.loan.domain.PreContractDisclosure;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Response DTO representing an LN-18 TKHK-6502 pre-contract consumer-credit disclosure sheet.
 */
public record PreContractDisclosureResponse(
    String disclosureId,
    String customerId,
    String purpose,
    BigDecimal principalAmount,
    String currency,
    BigDecimal nominalAnnualInterestRate,
    Integer termInMonths,
    BigDecimal allocationFee,
    BigDecimal bsmvRate,
    BigDecimal kkdfRate,
    BigDecimal monthlyInstallmentWithTaxes,
    BigDecimal totalInterestAmount,
    BigDecimal totalBsmvAmount,
    BigDecimal totalKkdfAmount,
    BigDecimal totalRepayableAmount,
    BigDecimal totalCostOfCredit,
    BigDecimal effectiveAnnualApr,
    Integer mandatoryCoolingOffDays,
    LocalDate issuedDate,
    LocalDate withdrawalDeadline,
    String regulationReference,
    Instant generatedAt
) {
    public static PreContractDisclosureResponse from(PreContractDisclosure disclosure, Instant generatedAt) {
        return new PreContractDisclosureResponse(
            disclosure.disclosureId(),
            disclosure.customerId().getValue(),
            disclosure.purpose().name(),
            disclosure.principalAmount().getAmount(),
            disclosure.principalAmount().getCurrency().getCurrencyCode(),
            disclosure.nominalAnnualRate().getAnnualRate(),
            disclosure.term().getMonths(),
            disclosure.allocationFee().getAmount(),
            disclosure.bsmvRate(),
            disclosure.kkdfRate(),
            disclosure.monthlyInstallmentWithTaxes().getAmount(),
            disclosure.totalInterestAmount().getAmount(),
            disclosure.totalBsmvAmount().getAmount(),
            disclosure.totalKkdfAmount().getAmount(),
            disclosure.totalRepayableAmount().getAmount(),
            disclosure.totalCostOfCredit().getAmount(),
            disclosure.effectiveAnnualApr(),
            disclosure.mandatoryCoolingOffDays(),
            disclosure.issuedDate(),
            disclosure.withdrawalDeadline(),
            disclosure.regulationReference(),
            generatedAt
        );
    }
}
