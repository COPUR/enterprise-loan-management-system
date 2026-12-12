package com.amanahfi.shared.domain.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void shouldCreateParseFormatCompareAndOperateWithIslamicFinanceRules() {
        Money aed100 = Money.aed(new BigDecimal("100"));
        Money aed50 = Money.of("50.00", "aed");
        Money zeroSar = Money.zero("SAR");

        assertThat(aed100.getCurrencyCode()).isEqualTo("AED");
        assertThat(aed100.toFormattedString()).isEqualTo("AED 100.00");
        assertThat(aed100.toString()).isEqualTo("AED 100.00");
        assertThat(Money.parse("AED 150.00")).isEqualTo(aed100.add(aed50));
        assertThat(aed100.subtract(aed50)).isEqualTo(Money.of(new BigDecimal("50"), "AED"));
        assertThat(aed100.multiply(new BigDecimal("1.5"))).isEqualTo(Money.of("150.00", "AED"));
        assertThat(aed100.divide(new BigDecimal("4"))).isEqualTo(Money.of("25.00", "AED"));

        assertThat(zeroSar.isZero()).isTrue();
        assertThat(zeroSar.isHalal()).isTrue();
        assertThat(zeroSar.canBeUsedForMurabaha()).isFalse();
        assertThat(aed100.isPositive()).isTrue();
        assertThat(aed100.canBeUsedForMurabaha()).isTrue();
        assertThat(aed100.isGreaterThan(aed50)).isTrue();
        assertThat(aed50.isLessThan(aed100)).isTrue();
        assertThat(aed100.hashCode()).isEqualTo(Money.of("100.000", "AED").hashCode());

        assertThat(Money.sar(BigDecimal.TEN).getCurrency()).isEqualTo("SAR");
        assertThat(Money.usd(BigDecimal.TEN).getCurrency()).isEqualTo("USD");
        assertThat(Money.eur(BigDecimal.TEN).getCurrency()).isEqualTo("EUR");
        assertThat(Money.qar(BigDecimal.TEN).getCurrency()).isEqualTo("QAR");
        assertThat(Money.kwd(BigDecimal.TEN).getCurrency()).isEqualTo("KWD");
        assertThat(Money.bhd(BigDecimal.TEN).getCurrency()).isEqualTo("BHD");
        assertThat(Money.tryLira(BigDecimal.TEN).getCurrency()).isEqualTo("TRY");
        assertThat(Money.pkr(BigDecimal.TEN).getCurrency()).isEqualTo("PKR");
    }

    @Test
    void shouldRejectNegativeDebtInvalidCurrenciesAndMismatchedOperations() {
        assertThatThrownBy(() -> Money.of((BigDecimal) null, "AED"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.of(new BigDecimal("-1"), "AED"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, "AE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.parse(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.parse("AED"))
                .isInstanceOf(IllegalArgumentException.class);

        Money aed = Money.aed(new BigDecimal("10"));
        Money usd = Money.usd(new BigDecimal("20"));
        assertThatThrownBy(() -> aed.add(usd)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aed.subtract(Money.aed(new BigDecimal("20"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aed.multiply(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aed.multiply(new BigDecimal("-1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aed.divide(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aed.divide(BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
