package com.amanahfi.payments.domain.payment;

import com.amanahfi.shared.domain.money.Money;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Payment Fee Entity
 * Represents fees associated with a payment
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentFee {

    private String feeId;

    private PaymentFeeType feeType;

    private Money amount;

    private String description;

    private LocalDateTime appliedAt;

    private Payment payment;

    public PaymentFee(PaymentFeeType feeType, Money amount, String description) {
        this.feeId = generateFeeId();
        this.feeType = feeType;
        this.amount = amount;
        this.description = description;
        this.appliedAt = LocalDateTime.now();
    }

    void assignToPayment(Payment payment) {
        this.payment = payment;
    }

    private String generateFeeId() {
        return "FEE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
