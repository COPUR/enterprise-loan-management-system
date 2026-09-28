package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

@Repository
@ConditionalOnExpression("'${open-finance.persistence.mode:memory}' == 'jdbc' || "
        + "'${open-finance.persistence.mode:memory}' == 'jpa'")
public class JdbcPaymentIdempotencyAdapter implements PaymentIdempotencyPort {

    private final JdbcTemplate jdbc;

    public JdbcPaymentIdempotencyAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Serializes first use of a (tpp_id, idempotency_key) binding. The lock is derived from the
     * injective {@link IdempotencyScope#canonicalKey()}, so no other scope can share it.
     */
    @Override
    public void acquireProcessingLock(String idempotencyKey, String tppId) {
        String lockKey = new IdempotencyScope(tppId, idempotencyKey).canonicalKey();
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", resultSet -> { }, lockKey);
    }

    /**
     * The (idempotency_key, tpp_id) binding is permanent: {@code expires_at} is only the minimum
     * retention floor, so an expired row still decides replay or conflict and is never reused.
     */
    @Override
    public Optional<IdempotencyRecord> find(String idempotencyKey, String tppId, Instant now) {
        return jdbc.query("""
                        SELECT idempotency_key, tpp_id, request_hash, payment_id, consent_id,
                               payment_status, interaction_id, payment_created_at, created_at, expires_at
                        FROM open_finance.payment_idempotency
                        WHERE idempotency_key = ? AND tpp_id = ?
                        """,
                (resultSet, rowNumber) -> new IdempotencyRecord(
                        resultSet.getString("idempotency_key"),
                        resultSet.getString("tpp_id"),
                        resultSet.getString("request_hash"),
                        new PaymentResult(
                                resultSet.getString("payment_id"),
                                resultSet.getString("consent_id"),
                                PaymentStatus.valueOf(resultSet.getString("payment_status")),
                                resultSet.getString("interaction_id"),
                                resultSet.getTimestamp("payment_created_at").toInstant(),
                                false
                        ),
                        resultSet.getTimestamp("created_at").toInstant(),
                        resultSet.getTimestamp("expires_at").toInstant()
                ),
                idempotencyKey,
                tppId
        ).stream().findFirst();
    }

    /**
     * Binds the key once and never updates an existing binding, which is idempotency evidence.
     * A key that is already bound fails closed so the payment transaction rolls back (409).
     */
    @Override
    public void save(IdempotencyRecord record) {
        PaymentResult result = record.result();
        int bound = jdbc.update("""
                INSERT INTO open_finance.payment_idempotency (
                    idempotency_key, tpp_id, request_hash, payment_id, consent_id,
                    payment_status, interaction_id, payment_created_at, created_at, expires_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (idempotency_key, tpp_id) DO NOTHING
                """,
                record.idempotencyKey(),
                record.tppId(),
                record.requestHash(),
                result.paymentId(),
                result.consentId(),
                result.status().name(),
                result.interactionId(),
                Timestamp.from(result.createdAt()),
                Timestamp.from(record.createdAt()),
                Timestamp.from(record.expiresAt())
        );
        if (bound != 1) {
            throw new IllegalStateException("Idempotency conflict");
        }
    }
}
