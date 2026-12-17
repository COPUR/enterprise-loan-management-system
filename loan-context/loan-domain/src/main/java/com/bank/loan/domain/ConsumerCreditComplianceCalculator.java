package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain service calculating BSMV, KKDF, effective APR, and TKHK-6502 pre-contract disclosures (LN-18).
 */
public class ConsumerCreditComplianceCalculator {

    private static final MathContext CALC_CONTEXT = MathContext.DECIMAL128;
    private static final BigDecimal CONSUMER_ALLOCATION_FEE_CAP_RATE = new BigDecimal("0.005");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal MAX_UPPER_RATE_BOUND = new BigDecimal("1024");
    private static final int APR_BISECTION_ITERATIONS = 100;

    private record AmortizationSummary(
        BigDecimal monthlyInstallment,
        BigDecimal totalInterest,
        BigDecimal totalBsmv,
        BigDecimal totalKkdf,
        BigDecimal[] installmentCashflows
    ) {}

    public PreContractDisclosure generatePreContractDisclosure(
            CustomerId customerId,
            LoanCompliancePurpose purpose,
            Money principal,
            InterestRate nominalAnnualRate,
            LoanTerm term,
            Money allocationFee,
            LocalDate issuedOn) {
        return generatePreContractDisclosure(
            customerId,
            purpose,
            principal,
            nominalAnnualRate,
            term,
            allocationFee,
            issuedOn,
            null
        );
    }

    public PreContractDisclosure generatePreContractDisclosure(
            CustomerId customerId,
            LoanCompliancePurpose purpose,
            Money principal,
            InterestRate nominalAnnualRate,
            LoanTerm term,
            Money allocationFee,
            LocalDate issuedOn,
            LocalDate contractDate) {
        Currency currency = validateInputs(
            customerId,
            purpose,
            principal,
            nominalAnnualRate,
            term,
            allocationFee,
            issuedOn,
            contractDate
        );
        int currencyScale = currency.getDefaultFractionDigits();

        AmortizationSummary schedule = buildAmortizationSchedule(
            principal.getAmount(),
            purpose,
            nominalAnnualRate,
            term.getMonths(),
            currencyScale,
            currency
        );

        BigDecimal allocationFeeBsmv = allocationFee.getAmount()
            .multiply(purpose.getBsmvRate(), CALC_CONTEXT)
            .setScale(currencyScale, RoundingMode.HALF_UP);
        BigDecimal totalBsmv = schedule.totalBsmv().add(allocationFeeBsmv);

        BigDecimal totalRepayable = principal.getAmount()
            .add(schedule.totalInterest())
            .add(schedule.totalBsmv())
            .add(schedule.totalKkdf());
        BigDecimal totalCost = schedule.totalInterest()
            .add(totalBsmv)
            .add(schedule.totalKkdf())
            .add(allocationFee.getAmount());
        BigDecimal netDisbursed = principal.getAmount()
            .subtract(allocationFee.getAmount())
            .subtract(allocationFeeBsmv);
        if (netDisbursed.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Allocation fee including BSMV must be less than principal amount");
        }
        BigDecimal effectiveAnnualApr = solveEffectiveAnnualApr(netDisbursed, schedule.installmentCashflows());
        int coolingOffDays = purpose.isConsumerLoan() ? PreContractDisclosure.STATUTORY_COOLING_OFF_DAYS : 0;
        LocalDate withdrawalDeadline = purpose.isConsumerLoan() && contractDate != null
            ? contractDate.plusDays(PreContractDisclosure.STATUTORY_COOLING_OFF_DAYS)
            : null;

        return new PreContractDisclosure(
            "DISC-" + UUID.randomUUID(),
            customerId,
            purpose,
            principal,
            nominalAnnualRate,
            term,
            allocationFee,
            purpose.getBsmvRate(),
            purpose.getKkdfRate(currency),
            Money.of(schedule.monthlyInstallment(), currency),
            Money.of(schedule.totalInterest(), currency),
            Money.of(totalBsmv, currency),
            Money.of(schedule.totalKkdf(), currency),
            Money.of(totalRepayable, currency),
            Money.of(totalCost, currency),
            effectiveAnnualApr,
            coolingOffDays,
            issuedOn,
            withdrawalDeadline,
            PreContractDisclosure.TKHK_REGULATION_REFERENCE
        );
    }

    private static Currency validateInputs(
            CustomerId customerId,
            LoanCompliancePurpose purpose,
            Money principal,
            InterestRate nominalAnnualRate,
            LoanTerm term,
            Money allocationFee,
            LocalDate issuedOn,
            LocalDate contractDate) {
        Objects.requireNonNull(customerId, "Customer ID cannot be null");
        Objects.requireNonNull(purpose, "Loan compliance purpose cannot be null");
        Objects.requireNonNull(principal, "Principal amount cannot be null");
        Objects.requireNonNull(nominalAnnualRate, "Nominal annual interest rate cannot be null");
        Objects.requireNonNull(term, "Loan term cannot be null");
        Objects.requireNonNull(allocationFee, "Allocation fee cannot be null");
        Objects.requireNonNull(issuedOn, "Issued date cannot be null");
        if (contractDate != null && contractDate.isBefore(issuedOn)) {
            throw new IllegalArgumentException("Contract date cannot precede disclosure issued date");
        }

        if (!principal.isPositive()) {
            throw new IllegalArgumentException("Principal amount must be positive");
        }
        Currency currency = principal.getCurrency();
        int currencyScale = currency.getDefaultFractionDigits();
        if (currencyScale < 0) {
            throw new IllegalArgumentException("Currency must define standard decimal fraction digits");
        }
        if (allocationFee.isNegative()) {
            throw new IllegalArgumentException("Allocation fee cannot be negative");
        }
        if (!allocationFee.getCurrency().equals(currency)) {
            throw new IllegalArgumentException("Allocation fee currency must match loan principal currency");
        }
        if (allocationFee.getAmount().compareTo(principal.getAmount()) >= 0) {
            throw new IllegalArgumentException("Allocation fee must be less than principal amount");
        }
        if (purpose.isConsumerLoan()) {
            BigDecimal statutoryMaxFee = principal.getAmount()
                .multiply(CONSUMER_ALLOCATION_FEE_CAP_RATE, CALC_CONTEXT)
                .setScale(currencyScale, RoundingMode.HALF_UP);
            if (allocationFee.getAmount().compareTo(statutoryMaxFee) > 0) {
                throw new IllegalArgumentException("Allocation fee exceeds statutory 0.5% consumer credit cap");
            }
        }
        return currency;
    }

    private static AmortizationSummary buildAmortizationSchedule(
            BigDecimal principalAmount,
            LoanCompliancePurpose purpose,
            InterestRate nominalAnnualRate,
            int months,
            int currencyScale,
            Currency currency) {
        BigDecimal nominalMonthlyRate = nominalAnnualRate.isZero()
            ? BigDecimal.ZERO
            : nominalAnnualRate.getMonthlyRate();
        BigDecimal kkdfRate = purpose.getKkdfRate(currency);
        BigDecimal effectiveMonthlyRate = nominalMonthlyRate.multiply(
            purpose.getTotalInterestTaxMultiplier(currency),
            CALC_CONTEXT
        );
        BigDecimal targetInstallment = calculateAnnuityPayment(
            principalAmount,
            effectiveMonthlyRate,
            months,
            currencyScale
        );

        BigDecimal remainingPrincipal = principalAmount;
        BigDecimal totalInterest = BigDecimal.ZERO;
        BigDecimal totalBsmv = BigDecimal.ZERO;
        BigDecimal totalKkdf = BigDecimal.ZERO;
        BigDecimal[] cashflows = new BigDecimal[months];

        for (int month = 0; month < months; month++) {
            BigDecimal interest = remainingPrincipal
                .multiply(nominalMonthlyRate, CALC_CONTEXT)
                .setScale(currencyScale, RoundingMode.HALF_UP);
            BigDecimal bsmv = interest
                .multiply(purpose.getBsmvRate(), CALC_CONTEXT)
                .setScale(currencyScale, RoundingMode.HALF_UP);
            BigDecimal kkdf = interest
                .multiply(kkdfRate, CALC_CONTEXT)
                .setScale(currencyScale, RoundingMode.HALF_UP);

            BigDecimal principalPart = month == months - 1
                ? remainingPrincipal
                : targetInstallment.subtract(interest).subtract(bsmv).subtract(kkdf)
                    .max(BigDecimal.ZERO)
                    .min(remainingPrincipal);

            totalInterest = totalInterest.add(interest);
            totalBsmv = totalBsmv.add(bsmv);
            totalKkdf = totalKkdf.add(kkdf);
            cashflows[month] = principalPart.add(interest).add(bsmv).add(kkdf);
            remainingPrincipal = remainingPrincipal.subtract(principalPart);
        }

        return new AmortizationSummary(targetInstallment, totalInterest, totalBsmv, totalKkdf, cashflows);
    }

    private static BigDecimal calculateAnnuityPayment(
            BigDecimal principal,
            BigDecimal monthlyRate,
            int months,
            int currencyScale) {
        if (monthlyRate.compareTo(BigDecimal.ZERO) == 0) {
            return principal.divide(BigDecimal.valueOf(months), currencyScale, RoundingMode.HALF_UP);
        }
        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate, CALC_CONTEXT);
        BigDecimal power = onePlusR.pow(months, CALC_CONTEXT);
        BigDecimal numerator = principal.multiply(monthlyRate, CALC_CONTEXT).multiply(power, CALC_CONTEXT);
        BigDecimal denominator = power.subtract(BigDecimal.ONE, CALC_CONTEXT);
        return numerator.divide(denominator, currencyScale, RoundingMode.HALF_UP);
    }

    private static BigDecimal solveEffectiveAnnualApr(BigDecimal netProceeds, BigDecimal[] cashflows) {
        BigDecimal low = BigDecimal.ZERO;
        BigDecimal high = BigDecimal.ONE;
        while (evaluateHornerNpv(netProceeds, cashflows, high).compareTo(BigDecimal.ZERO) > 0
                && high.compareTo(MAX_UPPER_RATE_BOUND) < 0) {
            low = high;
            high = high.multiply(TWO, CALC_CONTEXT);
        }

        for (int iter = 0; iter < APR_BISECTION_ITERATIONS; iter++) {
            BigDecimal mid = low.add(high, CALC_CONTEXT).divide(TWO, CALC_CONTEXT);
            if (evaluateHornerNpv(netProceeds, cashflows, mid).compareTo(BigDecimal.ZERO) > 0) {
                low = mid;
            } else {
                high = mid;
            }
        }

        BigDecimal monthlyIrr = low.add(high, CALC_CONTEXT).divide(TWO, CALC_CONTEXT);
        BigDecimal annualCompoundFactor = BigDecimal.ONE.add(monthlyIrr, CALC_CONTEXT).pow(12, CALC_CONTEXT);
        return annualCompoundFactor.subtract(BigDecimal.ONE, CALC_CONTEXT)
            .multiply(ONE_HUNDRED, CALC_CONTEXT)
            .setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * Evaluate NPV(r) = -netProceeds + sum_{k=1..N} cf_k / (1+r)^k using Horner's method in reverse.
     */
    private static BigDecimal evaluateHornerNpv(BigDecimal netProceeds, BigDecimal[] cashflows, BigDecimal monthlyRate) {
        BigDecimal discountFactor = BigDecimal.ONE.add(monthlyRate, CALC_CONTEXT);
        BigDecimal presentValue = BigDecimal.ZERO;
        for (int i = cashflows.length - 1; i >= 0; i--) {
            presentValue = presentValue.add(cashflows[i], CALC_CONTEXT).divide(discountFactor, CALC_CONTEXT);
        }
        return presentValue.subtract(netProceeds, CALC_CONTEXT);
    }
}
