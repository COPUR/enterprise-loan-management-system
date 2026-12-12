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
    private static final int APR_BISECTION_ITERATIONS = 80;

    public PreContractDisclosure generatePreContractDisclosure(
            CustomerId customerId,
            LoanCompliancePurpose purpose,
            Money principal,
            InterestRate nominalAnnualRate,
            LoanTerm term,
            Money allocationFee,
            LocalDate issuedOn) {
        Objects.requireNonNull(customerId, "Customer ID cannot be null");
        Objects.requireNonNull(purpose, "Loan compliance purpose cannot be null");
        Objects.requireNonNull(principal, "Principal amount cannot be null");
        Objects.requireNonNull(nominalAnnualRate, "Nominal annual interest rate cannot be null");
        Objects.requireNonNull(term, "Loan term cannot be null");
        Objects.requireNonNull(allocationFee, "Allocation fee cannot be null");
        Objects.requireNonNull(issuedOn, "Issued date cannot be null");

        if (!principal.isPositive()) {
            throw new IllegalArgumentException("Principal amount must be positive");
        }
        if (allocationFee.isNegative()) {
            throw new IllegalArgumentException("Allocation fee cannot be negative");
        }
        Currency currency = principal.getCurrency();
        if (!allocationFee.getCurrency().equals(currency)) {
            throw new IllegalArgumentException("Allocation fee currency must match loan principal currency");
        }
        if (purpose.isConsumerLoan()) {
            BigDecimal statutoryMaxFee = principal.getAmount()
                .multiply(CONSUMER_ALLOCATION_FEE_CAP_RATE, CALC_CONTEXT)
                .setScale(currency.getDefaultFractionDigits(), RoundingMode.HALF_UP);
            if (allocationFee.getAmount().compareTo(statutoryMaxFee) > 0) {
                throw new IllegalArgumentException("Allocation fee exceeds statutory 0.5% consumer credit cap");
            }
        }

        int months = term.getMonths();
        BigDecimal nominalMonthlyRate = nominalAnnualRate.isZero()
            ? BigDecimal.ZERO
            : nominalAnnualRate.getMonthlyRate();
        BigDecimal taxMultiplier = purpose.getTotalInterestTaxMultiplier();
        BigDecimal effectiveMonthlyRate = nominalMonthlyRate.multiply(taxMultiplier, CALC_CONTEXT);
        BigDecimal targetInstallment = calculateAnnuityPayment(principal.getAmount(), effectiveMonthlyRate, months);

        BigDecimal remainingPrincipal = principal.getAmount();
        BigDecimal totalInterest = BigDecimal.ZERO;
        BigDecimal totalBsmv = BigDecimal.ZERO;
        BigDecimal totalKkdf = BigDecimal.ZERO;
        BigDecimal[] installmentCashflows = new BigDecimal[months];

        for (int month = 0; month < months; month++) {
            BigDecimal interest = remainingPrincipal.multiply(nominalMonthlyRate, CALC_CONTEXT).setScale(2, RoundingMode.HALF_UP);
            BigDecimal bsmv = interest.multiply(purpose.getBsmvRate(), CALC_CONTEXT).setScale(2, RoundingMode.HALF_UP);
            BigDecimal kkdf = interest.multiply(purpose.getKkdfRate(), CALC_CONTEXT).setScale(2, RoundingMode.HALF_UP);

            BigDecimal principalPart;
            if (month == months - 1) {
                principalPart = remainingPrincipal;
            } else {
                principalPart = targetInstallment.subtract(interest).subtract(bsmv).subtract(kkdf);
                if (principalPart.compareTo(BigDecimal.ZERO) < 0) {
                    principalPart = BigDecimal.ZERO;
                } else if (principalPart.compareTo(remainingPrincipal) > 0) {
                    principalPart = remainingPrincipal;
                }
            }

            totalInterest = totalInterest.add(interest);
            totalBsmv = totalBsmv.add(bsmv);
            totalKkdf = totalKkdf.add(kkdf);
            installmentCashflows[month] = principalPart.add(interest).add(bsmv).add(kkdf);
            remainingPrincipal = remainingPrincipal.subtract(principalPart);
        }

        BigDecimal totalRepayable = principal.getAmount()
            .add(totalInterest)
            .add(totalBsmv)
            .add(totalKkdf);
        BigDecimal totalCost = totalInterest
            .add(totalBsmv)
            .add(totalKkdf)
            .add(allocationFee.getAmount());
        BigDecimal netDisbursed = principal.getAmount().subtract(allocationFee.getAmount());
        BigDecimal effectiveAnnualApr = solveEffectiveAnnualApr(netDisbursed, installmentCashflows);

        LocalDate withdrawalDeadline = issuedOn.plusDays(PreContractDisclosure.STATUTORY_COOLING_OFF_DAYS);

        return new PreContractDisclosure(
            "DISC-" + UUID.randomUUID(),
            customerId,
            purpose,
            principal,
            nominalAnnualRate,
            term,
            allocationFee,
            purpose.getBsmvRate(),
            purpose.getKkdfRate(),
            Money.of(targetInstallment, currency),
            Money.of(totalInterest, currency),
            Money.of(totalBsmv, currency),
            Money.of(totalKkdf, currency),
            Money.of(totalRepayable, currency),
            Money.of(totalCost, currency),
            effectiveAnnualApr,
            PreContractDisclosure.STATUTORY_COOLING_OFF_DAYS,
            issuedOn,
            withdrawalDeadline,
            PreContractDisclosure.TKHK_REGULATION_REFERENCE
        );
    }

    private static BigDecimal calculateAnnuityPayment(BigDecimal principal, BigDecimal monthlyRate, int months) {
        if (monthlyRate.compareTo(BigDecimal.ZERO) == 0) {
            return principal.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
        }
        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate, CALC_CONTEXT);
        BigDecimal power = onePlusR.pow(months, CALC_CONTEXT);
        BigDecimal numerator = principal.multiply(monthlyRate, CALC_CONTEXT).multiply(power, CALC_CONTEXT);
        BigDecimal denominator = power.subtract(BigDecimal.ONE, CALC_CONTEXT);
        return numerator.divide(denominator, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal solveEffectiveAnnualApr(BigDecimal netProceeds, BigDecimal[] cashflows) {
        if (netProceeds.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        double net = netProceeds.doubleValue();
        double low = 0.0d;
        double high = 1.0d;

        for (int iter = 0; iter < APR_BISECTION_ITERATIONS; iter++) {
            double mid = (low + high) / 2.0d;
            double npv = -net;
            double discount = 1.0d + mid;
            double factor = discount;
            for (BigDecimal cf : cashflows) {
                npv += cf.doubleValue() / factor;
                factor *= discount;
            }
            if (npv > 0.0d) {
                low = mid;
            } else {
                high = mid;
            }
        }
        double monthlyIrr = (low + high) / 2.0d;
        double effectiveAnnualPercent = (Math.pow(1.0d + monthlyIrr, 12) - 1.0d) * 100.0d;
        return BigDecimal.valueOf(effectiveAnnualPercent).setScale(2, RoundingMode.HALF_UP);
    }
}
