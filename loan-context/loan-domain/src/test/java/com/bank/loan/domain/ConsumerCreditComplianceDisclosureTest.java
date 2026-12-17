package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LN-18 Consumer-Credit Compliance: BSMV, KKDF, APR Disclosure & Pre-Contract Form")
class ConsumerCreditComplianceDisclosureTest {

    private final ConsumerCreditComplianceCalculator calculator = new ConsumerCreditComplianceCalculator();

    @Test
    @DisplayName("should compute 15% BSMV/KKDF taxes, BigDecimal APR, total cost of credit, and 14-day cooling-off form")
    void shouldComputeConsumerCreditTaxesAndAprDisclosure() {
        Currency tryCurrency = Currency.getInstance("TRY");
        Money principal = Money.of(new BigDecimal("100000.00"), tryCurrency);
        InterestRate nominalRate = InterestRate.of(new BigDecimal("24.00"));
        LoanTerm term = LoanTerm.ofMonths(12);
        Money allocationFee = Money.of(new BigDecimal("500.00"), tryCurrency);
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        PreContractDisclosure disclosure = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-001"),
            LoanCompliancePurpose.CONSUMER_CASH,
            principal,
            nominalRate,
            term,
            allocationFee,
            issuedOn
        );

        assertThat(disclosure.disclosureId()).startsWith("DISC-");
        assertThat(disclosure.purpose()).isEqualTo(LoanCompliancePurpose.CONSUMER_CASH);
        assertThat(disclosure.bsmvRate()).isEqualByComparingTo("0.1500");
        assertThat(disclosure.kkdfRate()).isEqualByComparingTo("0.1500");
        assertThat(disclosure.nominalAnnualRate().getAnnualRate()).isEqualByComparingTo("24.0000");
        // Tax-loaded rate = 0.02 * 1.30 = 0.026 => annuity PMT(100000, 0.026, 12) = 9807.83 TRY
        assertThat(disclosure.monthlyInstallmentWithTaxes().getAmount()).isEqualByComparingTo("9807.83");
        assertThat(disclosure.totalInterestAmount().getAmount()).isBetween(new BigDecimal("13600.00"), new BigDecimal("13700.00"));
        // P1: allocationFee 500.00 carries 15% BSMV (75.00) on top of interest BSMV (= totalKkdfAmount)
        BigDecimal allocationFeeBsmv = new BigDecimal("75.00");
        assertThat(disclosure.totalBsmvAmount().getAmount())
            .isEqualByComparingTo(disclosure.totalKkdfAmount().getAmount().add(allocationFeeBsmv));
        assertThat(disclosure.totalRepayableAmount().getAmount()).isBetween(new BigDecimal("117650.00"), new BigDecimal("117800.00"));
        assertThat(disclosure.totalCostOfCredit().getAmount()).isEqualByComparingTo(
            disclosure.totalRepayableAmount().getAmount()
                .subtract(principal.getAmount())
                .add(allocationFee.getAmount())
                .add(allocationFeeBsmv)
        );
        // P2: 4-decimal precision preserved in disclosed APR
        assertThat(disclosure.effectiveAnnualApr().scale()).isGreaterThanOrEqualTo(4);
        assertThat(disclosure.effectiveAnnualApr()).isBetween(new BigDecimal("37.0000"), new BigDecimal("38.0000"));
        assertThat(disclosure.mandatoryCoolingOffDays()).isEqualTo(14);
        // P2: Pre-contract issuance without contractDate leaves withdrawalDeadline null
        assertThat(disclosure.withdrawalDeadline()).isNull();
        assertThat(disclosure.regulationReference()).isEqualTo("TKHK-6502-V1");

        LocalDate contractDate = LocalDate.of(2026, 12, 20);
        PreContractDisclosure signedDisclosure = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-001"),
            LoanCompliancePurpose.CONSUMER_CASH,
            principal,
            nominalRate,
            term,
            allocationFee,
            issuedOn,
            contractDate
        );
        assertThat(signedDisclosure.withdrawalDeadline()).isEqualTo(LocalDate.of(2027, 1, 3));
        assertThat(signedDisclosure.effectiveAnnualApr()).isEqualByComparingTo(disclosure.effectiveAnnualApr());

        // Invalid contractDate before issuedOn fails fast
        assertThatThrownBy(() -> calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-001"),
            LoanCompliancePurpose.CONSUMER_CASH,
            principal,
            nominalRate,
            term,
            allocationFee,
            issuedOn,
            issuedOn.minusDays(1)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Contract date");
    }

    @Test
    @DisplayName("should apply 15%/15% on VEHICLE, 0%/0% on HOUSING, and 5%/0% on COMMERCIAL")
    void shouldApplyStatutoryPurposeRatesAndExemptions() {
        Currency tryCurrency = Currency.getInstance("TRY");
        Money principal = Money.of(new BigDecimal("200000.00"), tryCurrency);
        InterestRate nominalRate = InterestRate.of(new BigDecimal("18.00"));
        LoanTerm term = LoanTerm.ofMonths(24);
        Money zeroFee = Money.zero(tryCurrency);
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        PreContractDisclosure vehicle = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-VEH"),
            LoanCompliancePurpose.VEHICLE,
            principal,
            nominalRate,
            term,
            zeroFee,
            issuedOn
        );
        PreContractDisclosure housing = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-HSG"),
            LoanCompliancePurpose.HOUSING,
            principal,
            nominalRate,
            term,
            zeroFee,
            issuedOn
        );
        PreContractDisclosure commercial = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-COM"),
            LoanCompliancePurpose.COMMERCIAL,
            principal,
            nominalRate,
            term,
            zeroFee,
            issuedOn
        );

        assertThat(vehicle.bsmvRate()).isEqualByComparingTo("0.1500");
        assertThat(vehicle.kkdfRate()).isEqualByComparingTo("0.1500");
        assertThat(vehicle.monthlyInstallmentWithTaxes().getAmount()).isEqualByComparingTo("10514.42");

        assertThat(housing.bsmvRate()).isEqualByComparingTo("0.0000");
        assertThat(housing.kkdfRate()).isEqualByComparingTo("0.0000");
        assertThat(housing.totalBsmvAmount().isZero()).isTrue();
        assertThat(housing.totalKkdfAmount().isZero()).isTrue();
        assertThat(housing.monthlyInstallmentWithTaxes().getAmount()).isEqualByComparingTo("9984.82");

        assertThat(commercial.bsmvRate()).isEqualByComparingTo("0.0500");
        assertThat(commercial.kkdfRate()).isEqualByComparingTo("0.0000");
        assertThat(commercial.totalKkdfAmount().isZero()).isTrue();
        assertThat(commercial.monthlyInstallmentWithTaxes().getAmount()).isEqualByComparingTo("10072.01");
        // P2: Commercial non-consumer loan has 0 TKHK cooling-off days and no statutory withdrawal deadline
        assertThat(commercial.mandatoryCoolingOffDays()).isZero();
        assertThat(commercial.withdrawalDeadline()).isNull();

        // P2: Commercial loan in foreign currency (EUR) carries 1% KKDF
        PreContractDisclosure commercialEur = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-FX-COM"),
            LoanCompliancePurpose.COMMERCIAL,
            Money.of(new BigDecimal("100000.00"), Currency.getInstance("EUR")),
            nominalRate,
            term,
            Money.zero(Currency.getInstance("EUR")),
            issuedOn,
            issuedOn
        );
        assertThat(commercialEur.kkdfRate()).isEqualByComparingTo("0.0100");
        assertThat(commercialEur.totalKkdfAmount().getAmount()).isPositive();
        assertThat(commercialEur.mandatoryCoolingOffDays()).isZero();
        assertThat(commercialEur.withdrawalDeadline()).isNull();
    }

    @Test
    @DisplayName("should expand IRR upper bound cleanly on short-term high-fee commercial loans and reject fee >= principal")
    void shouldHandleDynamicIrrUpperBoundAndRejectNonPositiveNetProceeds() {
        Currency tryCurrency = Currency.getInstance("TRY");
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        // Net disbursed = 10000 - 6000 - (6000 * 0.05 BSMV) = 3700; 1-mo repayment = 10000 => r = 63/37/mo
        PreContractDisclosure highFeeCommercial = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-COM-IRR"),
            LoanCompliancePurpose.COMMERCIAL,
            Money.of(new BigDecimal("10000.00"), tryCurrency),
            InterestRate.zero(),
            LoanTerm.ofMonths(1),
            Money.of(new BigDecimal("6000.00"), tryCurrency),
            issuedOn
        );
        assertThat(highFeeCommercial.effectiveAnnualApr()).isGreaterThan(new BigDecimal("15000000.0000"));
        assertThat(highFeeCommercial.effectiveAnnualApr().scale()).isGreaterThanOrEqualTo(4);

        assertThatThrownBy(() -> calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-COM-BADFEE"),
            LoanCompliancePurpose.COMMERCIAL,
            Money.of(new BigDecimal("10000.00"), tryCurrency),
            InterestRate.zero(),
            LoanTerm.ofMonths(1),
            Money.of(new BigDecimal("10000.00"), tryCurrency),
            issuedOn
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("less than principal");
    }

    @Test
    @DisplayName("should respect currency default fraction digits (JPY 0, BHD 3), reject XAU, and compute APR for 0% nominal with fee")
    void shouldRespectCurrencyScaleAndComputeZeroRateFeeApr() {
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        PreContractDisclosure jpyDisclosure = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-JPY-001"),
            LoanCompliancePurpose.COMMERCIAL,
            Money.of(new BigDecimal("1000000"), Currency.getInstance("JPY")),
            InterestRate.of(new BigDecimal("12.00")),
            LoanTerm.ofMonths(12),
            Money.of(new BigDecimal("5000"), Currency.getInstance("JPY")),
            issuedOn
        );
        assertThat(jpyDisclosure.monthlyInstallmentWithTaxes().getAmount().scale()).isZero();
        assertThat(jpyDisclosure.kkdfRate()).isEqualByComparingTo("0.0100");
        assertThat(jpyDisclosure.totalCostOfCredit().getAmount()).isEqualByComparingTo(
            jpyDisclosure.totalInterestAmount().getAmount()
                .add(jpyDisclosure.totalBsmvAmount().getAmount())
                .add(jpyDisclosure.totalKkdfAmount().getAmount())
                .add(jpyDisclosure.allocationFee().getAmount())
        );
        assertThat(jpyDisclosure.totalRepayableAmount().getAmount()).isEqualByComparingTo(
            jpyDisclosure.principalAmount().getAmount()
                .add(jpyDisclosure.totalInterestAmount().getAmount())
                .add(jpyDisclosure.totalBsmvAmount().getAmount())
                .add(jpyDisclosure.totalKkdfAmount().getAmount())
                .subtract(new BigDecimal("250"))
        );

        PreContractDisclosure bhdDisclosure = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-BHD-001"),
            LoanCompliancePurpose.HOUSING,
            Money.of(new BigDecimal("10000.000"), Currency.getInstance("BHD")),
            InterestRate.of(new BigDecimal("12.00")),
            LoanTerm.ofMonths(12),
            Money.of(new BigDecimal("0.000"), Currency.getInstance("BHD")),
            issuedOn
        );
        assertThat(bhdDisclosure.monthlyInstallmentWithTaxes().getAmount().scale()).isEqualTo(3);

        Money xauPrincipal = Money.of(new BigDecimal("1000"), Currency.getInstance("XAU"));
        assertThatThrownBy(() -> calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-XAU-001"),
            LoanCompliancePurpose.COMMERCIAL,
            xauPrincipal,
            InterestRate.zero(),
            LoanTerm.ofMonths(6),
            Money.zero(Currency.getInstance("XAU")),
            issuedOn
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("fraction digits");

        Currency tryCurrency = Currency.getInstance("TRY");
        PreContractDisclosure zeroNominalWithFee = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-ZERO-FEE"),
            LoanCompliancePurpose.CONSUMER_CASH,
            Money.of(new BigDecimal("100000.00"), tryCurrency),
            InterestRate.zero(),
            LoanTerm.ofMonths(10),
            Money.of(new BigDecimal("500.00"), tryCurrency),
            issuedOn
        );
        assertThat(zeroNominalWithFee.monthlyInstallmentWithTaxes().getAmount()).isEqualByComparingTo("10000.00");
        assertThat(zeroNominalWithFee.totalInterestAmount().isZero()).isTrue();
        // P1: 500.00 fee + 75.00 BSMV = 575.00 total cost & tax
        assertThat(zeroNominalWithFee.totalBsmvAmount().getAmount()).isEqualByComparingTo("75.00");
        assertThat(zeroNominalWithFee.totalCostOfCredit().getAmount()).isEqualByComparingTo("575.00");
        assertThat(zeroNominalWithFee.effectiveAnnualApr().scale()).isGreaterThanOrEqualTo(4);
        assertThat(zeroNominalWithFee.effectiveAnnualApr()).isEqualByComparingTo("1.2671");

        Instant eventTime = Instant.parse("2026-12-12T08:00:00Z");
        PreContractDisclosureGeneratedEvent evt = new PreContractDisclosureGeneratedEvent(
            zeroNominalWithFee.disclosureId(),
            zeroNominalWithFee.customerId(),
            zeroNominalWithFee.purpose(),
            zeroNominalWithFee.principalAmount(),
            zeroNominalWithFee.effectiveAnnualApr(),
            zeroNominalWithFee.totalBsmvAmount().add(zeroNominalWithFee.totalKkdfAmount()),
            eventTime
        );
        assertThat(evt.getEventId()).isNotBlank();
        assertThat(evt.getOccurredOn()).isEqualTo(eventTime);
    }

    @Test
    @DisplayName("should enforce statutory 0.5% consumer fee cap and currency consistency")
    void shouldEnforceStatutoryAllocationFeeCapAndCurrencyChecks() {
        Currency tryCurrency = Currency.getInstance("TRY");
        Money principal = Money.of(new BigDecimal("100000.00"), tryCurrency);
        InterestRate nominalRate = InterestRate.of(new BigDecimal("24.00"));
        LoanTerm term = LoanTerm.ofMonths(12);
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        Money excessiveFee = Money.of(new BigDecimal("500.01"), tryCurrency);
        assertThatThrownBy(() -> calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-FEE"),
            LoanCompliancePurpose.CONSUMER_CASH,
            principal,
            nominalRate,
            term,
            excessiveFee,
            issuedOn
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("0.5%");

        Money wrongCurrencyFee = Money.aed(new BigDecimal("100.00"));
        assertThatThrownBy(() -> calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-CUR"),
            LoanCompliancePurpose.CONSUMER_CASH,
            principal,
            nominalRate,
            term,
            wrongCurrencyFee,
            issuedOn
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("currency");
    }
}
