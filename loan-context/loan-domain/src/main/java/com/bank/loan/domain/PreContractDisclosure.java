package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Objects;

/**
 * Immutable Value Object representing a TKHK-6502 pre-contract consumer-credit disclosure (LN-18).
 */
public record PreContractDisclosure(
    String disclosureId,
    CustomerId customerId,
    LoanCompliancePurpose purpose,
    Money principalAmount,
    InterestRate nominalAnnualRate,
    LoanTerm term,
    Money allocationFee,
    BigDecimal bsmvRate,
    BigDecimal kkdfRate,
    Money monthlyInstallmentWithTaxes,
    Money totalInterestAmount,
    Money totalBsmvAmount,
    Money totalKkdfAmount,
    Money totalRepayableAmount,
    Money totalCostOfCredit,
    BigDecimal effectiveAnnualApr,
    int mandatoryCoolingOffDays,
    LocalDate issuedDate,
    LocalDate withdrawalDeadline,
    String regulationReference
) {
    public static final int STATUTORY_COOLING_OFF_DAYS = 14;
    public static final String TKHK_REGULATION_REFERENCE = "TKHK-6502-V1";

    public PreContractDisclosure {
        if (disclosureId == null || disclosureId.isBlank()) {
            throw new IllegalArgumentException("Disclosure ID cannot be blank");
        }
        Objects.requireNonNull(customerId, "Customer ID cannot be null");
        Objects.requireNonNull(purpose, "Loan purpose cannot be null");
        Objects.requireNonNull(principalAmount, "Principal amount cannot be null");
        if (!principalAmount.isPositive()) {
            throw new IllegalArgumentException("Principal amount must be positive");
        }
        Objects.requireNonNull(nominalAnnualRate, "Nominal annual rate cannot be null");
        Objects.requireNonNull(term, "Loan term cannot be null");
        Objects.requireNonNull(allocationFee, "Allocation fee cannot be null");
        Objects.requireNonNull(bsmvRate, "BSMV rate cannot be null");
        Objects.requireNonNull(kkdfRate, "KKDF rate cannot be null");
        Objects.requireNonNull(monthlyInstallmentWithTaxes, "Monthly installment cannot be null");
        Objects.requireNonNull(totalInterestAmount, "Total interest cannot be null");
        Objects.requireNonNull(totalBsmvAmount, "Total BSMV cannot be null");
        Objects.requireNonNull(totalKkdfAmount, "Total KKDF cannot be null");
        Objects.requireNonNull(totalRepayableAmount, "Total repayable amount cannot be null");
        Objects.requireNonNull(totalCostOfCredit, "Total cost of credit cannot be null");
        Objects.requireNonNull(effectiveAnnualApr, "Effective APR cannot be null");
        if (purpose.isConsumerLoan()) {
            if (mandatoryCoolingOffDays != STATUTORY_COOLING_OFF_DAYS) {
                throw new IllegalArgumentException("Statutory cooling-off period must be 14 days for consumer loans");
            }
        } else if (mandatoryCoolingOffDays != 0) {
            throw new IllegalArgumentException("Commercial loans do not have statutory TKHK cooling-off days");
        }
        Objects.requireNonNull(issuedDate, "Issued date cannot be null");
        if (!purpose.isConsumerLoan() && withdrawalDeadline != null) {
            throw new IllegalArgumentException("Commercial loans must not carry a statutory cooling-off deadline");
        }
        if (purpose.isConsumerLoan()
                && withdrawalDeadline != null
                && withdrawalDeadline.isBefore(issuedDate.plusDays(STATUTORY_COOLING_OFF_DAYS))) {
            throw new IllegalArgumentException("Withdrawal deadline cannot precede issued date plus 14 days");
        }
        if (regulationReference == null || regulationReference.isBlank()) {
            throw new IllegalArgumentException("Regulation reference cannot be blank");
        }

        Currency expectedCurrency = principalAmount.getCurrency();
        assertMatchingCurrency(expectedCurrency, allocationFee, "Allocation fee");
        assertMatchingCurrency(expectedCurrency, monthlyInstallmentWithTaxes, "Monthly installment");
        assertMatchingCurrency(expectedCurrency, totalInterestAmount, "Total interest");
        assertMatchingCurrency(expectedCurrency, totalBsmvAmount, "Total BSMV");
        assertMatchingCurrency(expectedCurrency, totalKkdfAmount, "Total KKDF");
        assertMatchingCurrency(expectedCurrency, totalRepayableAmount, "Total repayable");
        assertMatchingCurrency(expectedCurrency, totalCostOfCredit, "Total cost of credit");
    }

    private static void assertMatchingCurrency(Currency expected, Money candidate, String fieldName) {
        if (!expected.equals(candidate.getCurrency())) {
            throw new IllegalArgumentException(fieldName + " currency must match principal currency");
        }
    }
}
