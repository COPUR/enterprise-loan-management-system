package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LN-18 Consumer-Credit Compliance: BSMV, KKDF, APR Disclosure & Pre-Contract Form")
class ConsumerCreditComplianceDisclosureTest {

    @Test
    @DisplayName("should compute 15% BSMV and 15% KKDF taxes, effective APR, and 14-day cooling-off pre-contract form for consumer cash loan")
    void shouldComputeConsumerCreditTaxesAndAprDisclosure() {
        ConsumerCreditComplianceCalculator calculator = new ConsumerCreditComplianceCalculator();
        Money principal = Money.of(new BigDecimal("100000.00"), Currency.getInstance("TRY"));
        InterestRate nominalRate = InterestRate.of(new BigDecimal("24.00"));
        LoanTerm term = LoanTerm.ofMonths(12);
        Money allocationFee = Money.of(new BigDecimal("500.00"), Currency.getInstance("TRY"));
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
        assertThat(disclosure.effectiveAnnualApr()).isGreaterThan(new BigDecimal("24.00"));
        assertThat(disclosure.totalBsmvAmount().getAmount()).isPositive();
        assertThat(disclosure.totalKkdfAmount().getAmount()).isEqualByComparingTo(disclosure.totalBsmvAmount().getAmount());
        assertThat(disclosure.totalInterestAmount().getAmount()).isPositive();
        assertThat(disclosure.monthlyInstallmentWithTaxes().getAmount()).isPositive();
        assertThat(disclosure.mandatoryCoolingOffDays()).isEqualTo(14);
        assertThat(disclosure.withdrawalDeadline()).isEqualTo(LocalDate.of(2026, 12, 26));
        assertThat(disclosure.regulationReference()).isEqualTo("TKHK-6502-V1");

        BigDecimal reconciledTotal = disclosure.principalAmount().getAmount()
            .add(disclosure.totalInterestAmount().getAmount())
            .add(disclosure.totalBsmvAmount().getAmount())
            .add(disclosure.totalKkdfAmount().getAmount());
        assertThat(disclosure.totalRepayableAmount().getAmount()).isEqualByComparingTo(reconciledTotal);
    }

    @Test
    @DisplayName("should apply 0% BSMV and 0% KKDF exemption on housing loans and 5% BSMV / 0% KKDF on commercial loans")
    void shouldApplyStatutoryPurposeExemptions() {
        ConsumerCreditComplianceCalculator calculator = new ConsumerCreditComplianceCalculator();
        Money principal = Money.of(new BigDecimal("200000.00"), Currency.getInstance("TRY"));
        InterestRate nominalRate = InterestRate.of(new BigDecimal("18.00"));
        LoanTerm term = LoanTerm.ofMonths(24);
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        PreContractDisclosure housing = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-HSG"),
            LoanCompliancePurpose.HOUSING,
            principal,
            nominalRate,
            term,
            Money.zero(principal.getCurrency()),
            issuedOn
        );
        PreContractDisclosure commercial = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-COM"),
            LoanCompliancePurpose.COMMERCIAL,
            principal,
            nominalRate,
            term,
            Money.zero(principal.getCurrency()),
            issuedOn
        );

        assertThat(housing.bsmvRate()).isEqualByComparingTo("0.0000");
        assertThat(housing.kkdfRate()).isEqualByComparingTo("0.0000");
        assertThat(housing.totalBsmvAmount().isZero()).isTrue();
        assertThat(housing.totalKkdfAmount().isZero()).isTrue();

        assertThat(commercial.bsmvRate()).isEqualByComparingTo("0.0500");
        assertThat(commercial.kkdfRate()).isEqualByComparingTo("0.0000");
        assertThat(commercial.totalBsmvAmount().getAmount()).isPositive();
        assertThat(commercial.totalKkdfAmount().isZero()).isTrue();
    }

    @Test
    @DisplayName("should reject consumer loan allocation fee exceeding statutory 0.5% cap or mismatched fee currency")
    void shouldEnforceStatutoryAllocationFeeCapAndCurrencyChecks() {
        ConsumerCreditComplianceCalculator calculator = new ConsumerCreditComplianceCalculator();
        Money principal = Money.of(new BigDecimal("100000.00"), Currency.getInstance("TRY"));
        InterestRate nominalRate = InterestRate.of(new BigDecimal("24.00"));
        LoanTerm term = LoanTerm.ofMonths(12);
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        Money excessiveFee = Money.of(new BigDecimal("500.01"), Currency.getInstance("TRY"));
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

        Money zeroFee = Money.zero(principal.getCurrency());
        PreContractDisclosure zeroInterest = calculator.generatePreContractDisclosure(
            CustomerId.of("CUST-TR-ZERO"),
            LoanCompliancePurpose.CONSUMER_CASH,
            principal,
            InterestRate.zero(),
            LoanTerm.ofMonths(10),
            zeroFee,
            issuedOn
        );
        assertThat(zeroInterest.totalInterestAmount().isZero()).isTrue();
        assertThat(zeroInterest.totalBsmvAmount().isZero()).isTrue();
        assertThat(zeroInterest.effectiveAnnualApr()).isEqualByComparingTo("0.00");

        PreContractDisclosureGeneratedEvent evt = new PreContractDisclosureGeneratedEvent(
            zeroInterest.disclosureId(),
            zeroInterest.customerId(),
            zeroInterest.purpose(),
            zeroInterest.principalAmount(),
            zeroInterest.effectiveAnnualApr(),
            zeroInterest.totalBsmvAmount().add(zeroInterest.totalKkdfAmount())
        );
        assertThat(evt.getEventId()).isNotBlank();
        assertThat(evt.getOccurredOn()).isNotNull();
        assertThat(evt.getEffectiveAnnualApr()).isEqualByComparingTo("0.00");
        assertThat(evt.getPrincipalAmount()).isEqualTo(principal);
        assertThat(evt.getPurpose()).isEqualTo(LoanCompliancePurpose.CONSUMER_CASH);
    }
}
