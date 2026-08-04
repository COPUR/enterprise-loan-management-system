package com.amanahfi.payments.infrastructure.persistence;

import com.amanahfi.payments.domain.payment.Payment;
import com.amanahfi.payments.domain.payment.PaymentFeeType;
import com.amanahfi.payments.domain.payment.PaymentType;
import com.amanahfi.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentPersistenceMapperTest {

    @Test
    void shouldMapPureDomainAggregateIntoJpaEntities() {
        Payment payment = Payment.create(
            "ACC-1", "ACC-2", Money.aed(new BigDecimal("100.00")), PaymentType.TRANSFER, "invoice"
        );
        payment.addFee(PaymentFeeType.PROCESSING_FEE, Money.aed(new BigDecimal("2.00")), "processing");

        PaymentJpaEntity entity = new PaymentPersistenceMapper().toEntity(payment);

        assertThat(entity.paymentId).isEqualTo(payment.getPaymentId());
        assertThat(entity.amount).isEqualByComparingTo("100.00");
        assertThat(entity.fees).singleElement().satisfies(fee -> {
            assertThat(fee.payment).isSameAs(entity);
            assertThat(fee.amount).isEqualByComparingTo("2.00");
        });
    }
}
