package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnPersistenceMode;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PersistenceMode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.Optional;

@Repository
@ConditionalOnPersistenceMode(PersistenceMode.JDBC)
public class JdbcPaymentTransactionAdapter implements PaymentTransactionPort {

    private final JdbcTemplate jdbc;

    public JdbcPaymentTransactionAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PaymentTransaction save(PaymentTransaction transaction) {
        try {
            insertOrUpdateStatus(transaction);
        } catch (DuplicateKeyException exception) {
            throw IdempotencyBindingConflict.translate(exception);
        }
        return transaction;
    }

    private void insertOrUpdateStatus(PaymentTransaction transaction) {
        jdbc.update("""
                INSERT INTO open_finance.payment_transaction (
                    payment_id, consent_id, tpp_id, idempotency_key, status,
                    debtor_account_id, creditor_account_identification, amount, currency,
                    requested_execution_date, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (payment_id) DO UPDATE SET
                    status = EXCLUDED.status,
                    updated_at = EXCLUDED.updated_at
                """,
                transaction.paymentId(),
                transaction.consentId(),
                transaction.tppId(),
                transaction.idempotencyKey(),
                transaction.status().name(),
                transaction.debtorAccountId(),
                transaction.creditorAccountIdentification(),
                transaction.amount(),
                transaction.currency(),
                transaction.requestedExecutionDate() == null ? null : Date.valueOf(transaction.requestedExecutionDate()),
                Timestamp.from(transaction.createdAt()),
                Timestamp.from(transaction.updatedAt())
        );
    }

    @Override
    public Optional<PaymentTransaction> findByPaymentId(String paymentId) {
        return jdbc.query("""
                        SELECT payment_id, consent_id, tpp_id, idempotency_key, status,
                               debtor_account_id, creditor_account_identification, amount, currency,
                               requested_execution_date, created_at, updated_at
                        FROM open_finance.payment_transaction
                        WHERE payment_id = ?
                        """,
                (resultSet, rowNumber) -> new PaymentTransaction(
                        resultSet.getString("payment_id"),
                        resultSet.getString("consent_id"),
                        resultSet.getString("tpp_id"),
                        resultSet.getString("idempotency_key"),
                        PaymentStatus.valueOf(resultSet.getString("status")),
                        resultSet.getString("debtor_account_id"),
                        resultSet.getString("creditor_account_identification"),
                        resultSet.getBigDecimal("amount"),
                        resultSet.getString("currency"),
                        resultSet.getObject("requested_execution_date", java.time.LocalDate.class),
                        resultSet.getTimestamp("created_at").toInstant(),
                        resultSet.getTimestamp("updated_at").toInstant()
                ),
                paymentId
        ).stream().findFirst();
    }
}
