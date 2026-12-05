package com.amanahfi.payments.domain.payment;

import com.amanahfi.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentDomainLifecycleTest {

    @Test
    void executesCbdcCrossCurrencyAndStablecoinLifecycles() {
        Payment cbdc = Payment.createCbdcPayment("ACC-1", "ACC-2", Money.aed(new BigDecimal("1000.00")), "CBDC-REF")
            .withIslamicCompliance(true);
        assertThat(cbdc.isCbdcPayment()).isTrue();
        assertThat(cbdc.isIslamicCompliant()).isTrue();
        assertThat(cbdc.canSettleInstantly()).isTrue();
        assertThat(cbdc.getMaxSettlementTimeSeconds()).isEqualTo(5);
        assertThat(cbdc.canChargeInterest()).isFalse();
        assertThat(cbdc.canIncludeProfitSharing()).isTrue();
        assertThat(cbdc.getTotalFees()).isEqualTo(Money.zero("AED"));

        cbdc.markComplianceChecked("CHK-1", "Sanctions clear");
        assertThat(cbdc.isComplianceChecked()).isTrue();

        cbdc.addFee(PaymentFeeType.PROCESSING_FEE, Money.aed(new BigDecimal("5.00")), "Network fee");
        assertThat(cbdc.getTotalFees()).isEqualTo(Money.aed(new BigDecimal("5.00")));
        assertThat(cbdc.getTotalAmountWithFees()).isEqualTo(Money.aed(new BigDecimal("1005.00")));

        cbdc.process("PROC-1");
        cbdc.complete("SETTLE-1");
        assertThat(cbdc.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(cbdc.meetsInstantSettlementRequirement()).isTrue();
        assertThat(cbdc.getDomainEvents()).hasSize(7);
        cbdc.clearDomainEvents();
        assertThat(cbdc.getDomainEvents()).isEmpty();

        assertThatThrownBy(() -> cbdc.process("PROC-2")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cbdc.fail("LATE")).isInstanceOf(IllegalStateException.class);

        Payment fx = Payment.createCrossCurrency("ACC-1", "ACC-2", Money.of(new BigDecimal("200.00"), "USD"), "FX-1")
            .withIslamicCompliance(false);
        assertThat(fx.requiresCurrencyConversion()).isTrue();
        assertThat(fx.getMaxSettlementTimeSeconds()).isEqualTo(86400);
        assertThat(fx.canChargeInterest()).isTrue();
        assertThat(fx.canIncludeProfitSharing()).isFalse();
        fx.fail("FX quote expired");
        assertThat(fx.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThatThrownBy(() -> fx.process("PROC-3")).isInstanceOf(IllegalStateException.class);

        Payment stable = Payment.createStablecoinPayment(
            "ACC-1", "ACC-2", Money.of(new BigDecimal("50.00"), "USD"), "USDC", "STABLE-1"
        );
        assertThat(stable.isStablecoinPayment()).isTrue();
        assertThat(stable.getStablecoinType()).isEqualTo("USDC");
    }

    @Test
    void enforcesValidationLimitsIslamicComplianceAndFeeCurrency() {
        assertThatThrownBy(() -> Payment.createCbdcPayment("ACC-1", "ACC-2", Money.of(new BigDecimal("10.00"), "USD"), "R"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("", "ACC-2", Money.aed(new BigDecimal("10.00")), PaymentType.TRANSFER, "R"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("ACC-1", "", Money.aed(new BigDecimal("10.00")), PaymentType.TRANSFER, "R"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("ACC-1", "ACC-1", Money.aed(new BigDecimal("10.00")), PaymentType.TRANSFER, "R"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("ACC-1", "ACC-2", Money.zero("AED"), PaymentType.TRANSFER, "R"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("ACC-1", "ACC-2", Money.aed(new BigDecimal("10.00")), PaymentType.TRANSFER, " "))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create(
            "ACC-1", "ACC-2", Money.aed(new BigDecimal("600000.00")), PaymentType.TRANSFER, "OVER-LIMIT"
        )).isInstanceOf(PaymentLimitExceededException.class);

        Payment islamic = Payment.create("ACC-1", "ACC-2", Money.aed(new BigDecimal("50.00")), PaymentType.TRANSFER, "R")
            .withIslamicCompliance(true);
        assertThatThrownBy(() -> islamic.complete("NO-PROC"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> islamic.addFee(PaymentFeeType.INTEREST_CHARGE, Money.aed(new BigDecimal("1.00")), "bad"))
            .isInstanceOf(IslamicComplianceViolationException.class);
        assertThatThrownBy(() -> islamic.addFee(PaymentFeeType.LATE_PAYMENT_INTEREST, Money.aed(new BigDecimal("1.00")), "bad"))
            .isInstanceOf(IslamicComplianceViolationException.class);
        assertThatThrownBy(() -> islamic.addFee(PaymentFeeType.PROCESSING_FEE, Money.of(new BigDecimal("1.00"), "USD"), "fx"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
