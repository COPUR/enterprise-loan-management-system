package com.amanahfi.payments.domain.payment;

import com.amanahfi.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentDomainTest {

    @Test
    void shouldCreateProcessCompleteCbdcStablecoinAndCrossCurrencyPaymentsWithIslamicFees() {
        Payment cbdc = Payment.createCbdcPayment("ACC-SRC", "ACC-DST", Money.aed(new BigDecimal("1000.00")), "REF-CBDC")
                .withIslamicCompliance(true);
        assertThat(cbdc.isCbdcPayment()).isTrue();
        assertThat(cbdc.canSettleInstantly()).isTrue();
        assertThat(cbdc.getMaxSettlementTimeSeconds()).isEqualTo(5);
        assertThat(cbdc.isIslamicCompliant()).isTrue();
        assertThat(cbdc.canChargeInterest()).isFalse();
        assertThat(cbdc.canIncludeProfitSharing()).isTrue();
        assertThat(cbdc.getTotalFees()).isEqualTo(Money.zero("AED"));

        cbdc.addFee(PaymentFeeType.SERVICE_CHARGE, Money.aed(new BigDecimal("5.00")), "Halal fee");
        assertThat(cbdc.getTotalFees()).isEqualTo(Money.aed(new BigDecimal("5.00")));
        assertThat(cbdc.getTotalAmountWithFees()).isEqualTo(Money.aed(new BigDecimal("1005.00")));
        assertThat(cbdc.getFees().get(0).getFeeId()).startsWith("FEE-");
        assertThat(cbdc.getFees().get(0).getPayment()).isSameAs(cbdc);

        cbdc.markComplianceChecked("CMP-1", "AML/Sharia clean");
        assertThat(cbdc.isComplianceChecked()).isTrue();

        assertThatThrownBy(() -> cbdc.complete("TOO-EARLY")).isInstanceOf(IllegalStateException.class);
        cbdc.process("PROC-1");
        cbdc.complete("STL-1");
        assertThat(cbdc.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(cbdc.meetsInstantSettlementRequirement()).isTrue();
        assertThatThrownBy(() -> cbdc.fail("TOO-LATE")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cbdc.process("REPROCESS")).isInstanceOf(IllegalStateException.class);

        Payment cross = Payment.createCrossCurrency("ACC-1", "ACC-2", Money.usd(BigDecimal.TEN), "REF-FX");
        assertThat(cross.requiresCurrencyConversion()).isTrue();
        assertThat(cross.getMaxSettlementTimeSeconds()).isEqualTo(86400);

        Payment stable = Payment.createStablecoinPayment("ACC-1", "ACC-2", Money.usd(BigDecimal.TEN), "USDC", "REF-STB");
        assertThat(stable.isStablecoinPayment()).isTrue();
        assertThat(stable.getStablecoinType()).isEqualTo("USDC");
        stable.fail("Network timeout");
        assertThat(stable.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThatThrownBy(() -> stable.process("AFTER-FAIL")).isInstanceOf(IllegalStateException.class);
        stable.clearDomainEvents();
        assertThat(stable.getDomainEvents()).isEmpty();
    }

    @Test
    void shouldRejectInvalidParametersLimitsInterestFeesAndCurrencyMismatch() {
        assertThatThrownBy(() -> Payment.createCbdcPayment("A", "B", Money.usd(BigDecimal.TEN), "REF"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("A", "A", Money.aed(BigDecimal.TEN), PaymentType.TRANSFER, "REF"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create(" ", "B", Money.aed(BigDecimal.TEN), PaymentType.TRANSFER, "REF"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("A", "B", Money.zero("AED"), PaymentType.TRANSFER, "REF"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("A", "B", Money.aed(BigDecimal.TEN), PaymentType.TRANSFER, " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Payment.create("A", "B", Money.aed(new BigDecimal("500001.00")), PaymentType.TRANSFER, "REF"))
                .isInstanceOf(PaymentLimitExceededException.class);

        Payment islamic = Payment.create("A", "B", Money.aed(BigDecimal.TEN), PaymentType.MURABAHA_PAYMENT, "REF")
                .withIslamicCompliance(true);
        assertThatThrownBy(() -> islamic.addFee(PaymentFeeType.INTEREST_CHARGE, Money.aed(BigDecimal.ONE), "Riba"))
                .isInstanceOf(IslamicComplianceViolationException.class);
        assertThatThrownBy(() -> islamic.addFee(PaymentFeeType.SERVICE_CHARGE, Money.usd(BigDecimal.ONE), "USD"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
