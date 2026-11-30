package com.amanahfi.payments.infrastructure.persistence;

import com.amanahfi.payments.domain.payment.PaymentStatus;
import com.amanahfi.payments.domain.payment.PaymentType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "payments", schema = "amanahfi_payments")
class PaymentJpaEntity {
    @Id
    @Column(name = "payment_id", nullable = false, updatable = false)
    String paymentId;
    @Column(name = "from_account_id", nullable = false)
    String fromAccountId;
    @Column(name = "to_account_id", nullable = false)
    String toAccountId;
    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    BigDecimal amount;
    @Column(name = "currency", nullable = false, length = 3)
    String currency;
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_type", nullable = false)
    PaymentType paymentType;
    @Column(nullable = false)
    String reference;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    PaymentStatus status;
    @Column(name = "created_at", nullable = false)
    LocalDateTime createdAt;
    @Column(name = "processed_at")
    LocalDateTime processedAt;
    @Column(name = "completed_at")
    LocalDateTime completedAt;
    @Column(name = "failed_at")
    LocalDateTime failedAt;
    @Column(name = "processing_reference")
    String processingReference;
    @Column(name = "settlement_reference")
    String settlementReference;
    @Column(name = "failure_reason")
    String failureReason;
    @Column(name = "islamic_compliant", nullable = false)
    boolean islamicCompliant;
    @Column(name = "cbdc_payment", nullable = false)
    boolean cbdcPayment;
    @Column(name = "stablecoin_payment", nullable = false)
    boolean stablecoinPayment;
    @Column(name = "stablecoin_type")
    String stablecoinType;
    @Column(name = "requires_currency_conversion", nullable = false)
    boolean requiresCurrencyConversion;
    @Column(name = "source_currency", length = 3)
    String sourceCurrency;
    @Column(name = "target_currency", length = 3)
    String targetCurrency;
    @Column(name = "compliance_checked", nullable = false)
    boolean complianceChecked;
    @Column(name = "compliance_check_reference")
    String complianceCheckReference;
    @Column(name = "compliance_notes")
    String complianceNotes;
    @Column(name = "settlement_time_seconds")
    Long settlementTimeSeconds;
    @OneToMany(mappedBy = "payment", cascade = CascadeType.ALL, orphanRemoval = true)
    List<PaymentFeeJpaEntity> fees = new ArrayList<>();
}
