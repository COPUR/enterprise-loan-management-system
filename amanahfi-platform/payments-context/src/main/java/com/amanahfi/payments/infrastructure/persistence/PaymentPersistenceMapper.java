package com.amanahfi.payments.infrastructure.persistence;

import com.amanahfi.payments.domain.payment.Payment;
import com.amanahfi.payments.domain.payment.PaymentFee;
import org.springframework.stereotype.Component;

@Component
class PaymentPersistenceMapper {

    PaymentJpaEntity toEntity(Payment payment) {
        PaymentJpaEntity entity = new PaymentJpaEntity();
        entity.paymentId = payment.getPaymentId();
        entity.fromAccountId = payment.getFromAccountId();
        entity.toAccountId = payment.getToAccountId();
        entity.amount = payment.getAmount().getAmount();
        entity.currency = payment.getAmount().getCurrency();
        entity.paymentType = payment.getPaymentType();
        entity.reference = payment.getReference();
        entity.status = payment.getStatus();
        entity.createdAt = payment.getCreatedAt();
        entity.processedAt = payment.getProcessedAt();
        entity.completedAt = payment.getCompletedAt();
        entity.failedAt = payment.getFailedAt();
        entity.processingReference = payment.getProcessingReference();
        entity.settlementReference = payment.getSettlementReference();
        entity.failureReason = payment.getFailureReason();
        entity.islamicCompliant = payment.isIslamicCompliant();
        entity.cbdcPayment = payment.isCbdcPayment();
        entity.stablecoinPayment = payment.isStablecoinPayment();
        entity.stablecoinType = payment.getStablecoinType();
        entity.requiresCurrencyConversion = payment.requiresCurrencyConversion();
        entity.sourceCurrency = payment.getSourceCurrency();
        entity.targetCurrency = payment.getTargetCurrency();
        entity.complianceChecked = payment.isComplianceChecked();
        entity.complianceCheckReference = payment.getComplianceCheckReference();
        entity.complianceNotes = payment.getComplianceNotes();
        entity.settlementTimeSeconds = payment.getSettlementTimeSeconds();
        entity.fees = payment.getFees().stream().map(fee -> fee(fee, entity)).toList();
        return entity;
    }

    private static PaymentFeeJpaEntity fee(PaymentFee fee, PaymentJpaEntity payment) {
        PaymentFeeJpaEntity entity = new PaymentFeeJpaEntity();
        entity.feeId = fee.getFeeId();
        entity.feeType = fee.getFeeType();
        entity.amount = fee.getAmount().getAmount();
        entity.currency = fee.getAmount().getCurrency();
        entity.description = fee.getDescription();
        entity.appliedAt = fee.getAppliedAt();
        entity.payment = payment;
        return entity;
    }
}
