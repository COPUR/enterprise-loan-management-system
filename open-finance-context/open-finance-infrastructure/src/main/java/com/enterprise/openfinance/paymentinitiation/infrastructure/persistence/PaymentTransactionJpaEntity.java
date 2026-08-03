package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "payment_transaction", schema = "open_finance")
public class PaymentTransactionJpaEntity {

    @Id
    @Column(name = "payment_id", nullable = false, updatable = false, length = 80)
    private String paymentId;

    @Column(name = "consent_id", nullable = false, updatable = false, length = 120)
    private String consentId;

    @Column(name = "tpp_id", nullable = false, updatable = false, length = 120)
    private String tppId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 160)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 64)
    private PaymentStatus status;

    @Column(name = "debtor_account_id", nullable = false, updatable = false, length = 160)
    private String debtorAccountId;

    @Column(name = "creditor_account_identification", nullable = false, updatable = false, length = 160)
    private String creditorAccountIdentification;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, updatable = false, length = 3, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "requested_execution_date", updatable = false)
    private LocalDate requestedExecutionDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentTransactionJpaEntity() {
    }

    private PaymentTransactionJpaEntity(PaymentTransaction transaction) {
        this.paymentId = transaction.paymentId();
        this.consentId = transaction.consentId();
        this.tppId = transaction.tppId();
        this.idempotencyKey = transaction.idempotencyKey();
        this.status = transaction.status();
        this.debtorAccountId = transaction.debtorAccountId();
        this.creditorAccountIdentification = transaction.creditorAccountIdentification();
        this.amount = transaction.amount();
        this.currency = transaction.currency();
        this.requestedExecutionDate = transaction.requestedExecutionDate();
        this.createdAt = transaction.createdAt();
        this.updatedAt = transaction.updatedAt();
    }

    public static PaymentTransactionJpaEntity fromDomain(PaymentTransaction transaction) {
        return new PaymentTransactionJpaEntity(transaction);
    }

    public PaymentTransaction toDomain() {
        return new PaymentTransaction(
                paymentId,
                consentId,
                tppId,
                idempotencyKey,
                status,
                debtorAccountId,
                creditorAccountIdentification,
                amount,
                currency,
                requestedExecutionDate,
                createdAt,
                updatedAt
        );
    }

    public String getPaymentId() {
        return paymentId;
    }
}
