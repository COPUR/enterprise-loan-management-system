package com.amanahfi.murabaha.domain.contract;

import com.amanahfi.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MurabahaContractTest {

    @Test
    void shouldLifecycleMurabahaContractFromDraftToCompletionWithAssetBacking() {
        LocalDate futureDelivery = LocalDate.now().plusDays(14);
        MurabahaContract contract = MurabahaContract.create(
                "CUST-MUR-1",
                "Commercial Solar Inverter",
                Money.aed(new BigDecimal("12000.00")),
                Money.aed(new BigDecimal("1200.00")),
                6,
                futureDelivery
        );

        assertThat(contract.getContractId()).startsWith("MUR-");
        assertThat(contract.getStatus()).isEqualTo(ContractStatus.DRAFT);
        assertThat(contract.getTotalSellingPrice()).isEqualTo(Money.aed(new BigDecimal("13200.00")));
        assertThat(contract.getMonthlyInstallmentAmount()).isEqualTo(Money.aed(new BigDecimal("2200.00")));
        assertThat(contract.getProfitRate()).isEqualByComparingTo("0.1000");
        assertThat(contract.isProfitRateWithinLimits()).isTrue();
        assertThat(contract.isTermWithinLimits()).isTrue();
        assertThat(contract.isShariahCompliant()).isTrue();
        assertThat(contract.hasInterestBasedCharges()).isFalse();
        assertThat(contract.hasAssetBacking()).isTrue();
        assertThat(contract.allowsSpeculation()).isFalse();
        assertThat(contract.requiresActualOwnership()).isTrue();

        assertThatThrownBy(() -> contract.activate("ACT-EARLY"))
                .isInstanceOf(IllegalStateException.class);

        contract.approveByShariahBoard("SSB-001", "AAOIFI FAS-2 compliant");
        assertThat(contract.getStatus()).isEqualTo(ContractStatus.SHARIA_APPROVED);
        assertThatThrownBy(() -> contract.approveByShariahBoard("SSB-002", "Dup"))
                .isInstanceOf(IllegalStateException.class);

        contract.confirmAssetDelivery("DEL-001", "Delivered to warehouse");
        assertThat(contract.isAssetDelivered()).isTrue();

        contract.activate("ACT-001");
        assertThat(contract.getStatus()).isEqualTo(ContractStatus.ACTIVE);
        assertThat(contract.getInstallmentSchedule()).hasSize(6);
        assertThat(contract.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("13200.00")));

        for (int i = 1; i <= 6; i++) {
            contract.recordInstallmentPayment(i, Money.aed(new BigDecimal("2200.00")), "PAY-" + i);
        }
        assertThat(contract.getStatus()).isEqualTo(ContractStatus.COMPLETED);
        assertThat(contract.getOutstandingBalance()).isEqualTo(Money.zero("AED"));
    }

    @Test
    void shouldHandleEarlySettlementDefaultOverdueScheduleAndBusinessRuleValidation() {
        LocalDate futureDelivery = LocalDate.now().plusDays(10);
        MurabahaContract earlySettle = MurabahaContract.create(
                "CUST-MUR-2", "Logistics Van",
                Money.aed(new BigDecimal("20000.00")), Money.aed(new BigDecimal("2000.00")),
                12, futureDelivery
        );
        earlySettle.approveByShariahBoard("SSB-001", "Approved");
        earlySettle.activate("ACT-002");
        earlySettle.settleEarly(Money.aed(new BigDecimal("21000.00")), "EARLY-1");
        assertThat(earlySettle.getStatus()).isEqualTo(ContractStatus.SETTLED);

        MurabahaContract defaulted = MurabahaContract.create(
                "CUST-MUR-3", "Forklift",
                Money.aed(new BigDecimal("20000.00")), Money.aed(new BigDecimal("2000.00")),
                12, futureDelivery
        );
        defaulted.approveByShariahBoard("SSB-001", "Approved");
        defaulted.activate("ACT-003");
        assertThatThrownBy(() -> defaulted.recordInstallmentPayment(99, Money.aed(BigDecimal.TEN), "X"))
                .isInstanceOf(IllegalArgumentException.class);
        defaulted.markAsDefault("NON_PAYMENT");
        assertThat(defaulted.getStatus()).isEqualTo(ContractStatus.DEFAULTED);

        InstallmentSchedule past = new InstallmentSchedule(1, Money.aed(BigDecimal.TEN), LocalDate.now().minusDays(2));
        assertThat(past.isOverdue()).isTrue();
        past.markAsPaid(Money.aed(BigDecimal.TEN), "PAID-1");
        assertThat(past.isOverdue()).isFalse();

        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Laptop", Money.aed(new BigDecimal("5000.00")), Money.aed(new BigDecimal("500.00")),
                12, futureDelivery))
                .isInstanceOf(InvalidContractAmountException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.aed(new BigDecimal("3000.00")),
                12, futureDelivery))
                .isInstanceOf(ExcessiveProfitRateException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.aed(new BigDecimal("500.00")),
                3, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                " ", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.aed(new BigDecimal("500.00")),
                12, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", " ", Money.aed(new BigDecimal("10000.00")), Money.aed(new BigDecimal("500.00")),
                12, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.zero("AED"), Money.aed(new BigDecimal("500.00")),
                12, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.zero("AED"),
                12, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.usd(new BigDecimal("500.00")),
                12, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.aed(new BigDecimal("500.00")),
                0, futureDelivery))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MurabahaContract.create(
                "CUST-X", "Solar Array", Money.aed(new BigDecimal("10000.00")), Money.aed(new BigDecimal("500.00")),
                12, LocalDate.now().minusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> earlySettle.recordInstallmentPayment(1, Money.aed(BigDecimal.TEN), "X"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> earlySettle.settleEarly(Money.aed(BigDecimal.TEN), "X"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> earlySettle.markAsDefault("X"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(defaulted.getDomainEvents()).isNotEmpty();
        defaulted.clearDomainEvents();
        assertThat(defaulted.getDomainEvents()).isEmpty();
        assertThat(new InvalidContractAmountException("bad", new RuntimeException("min")).getCause()).hasMessage("min");
        assertThat(new ExcessiveProfitRateException("high", new RuntimeException("rate")).getCause()).hasMessage("rate");
    }
}
