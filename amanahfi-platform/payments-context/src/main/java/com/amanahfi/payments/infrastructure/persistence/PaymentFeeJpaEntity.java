package com.amanahfi.payments.infrastructure.persistence;

import com.amanahfi.payments.domain.payment.PaymentFeeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payment_fees", schema = "amanahfi_payments")
class PaymentFeeJpaEntity {
    @Id
    @Column(name = "fee_id", nullable = false, updatable = false)
    String feeId;
    @Enumerated(EnumType.STRING)
    @Column(name = "fee_type", nullable = false)
    PaymentFeeType feeType;
    @Column(nullable = false, precision = 19, scale = 2)
    BigDecimal amount;
    @Column(nullable = false, length = 3)
    String currency;
    @Column(nullable = false)
    String description;
    @Column(name = "applied_at", nullable = false)
    LocalDateTime appliedAt;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    PaymentJpaEntity payment;
}
