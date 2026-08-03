package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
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

    @Override
    public void acquireProcessingLock(String idempotencyKey, String tppId) {
        String lockKey = tppId + ":" + idempotencyKey;
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", resultSet -> { }, lockKey);
    }

    @Override
    public Optional<IdempotencyRecord> find(String idempotencyKey, String tppId, Instant now) {
        return jdbc.query("""
                        SELECT idempotency_key, tpp_id, request_hash, payment_id, consent_id,
                               payment_status, interaction_id, payment_created_at, created_at, expires_at
                        FROM open_finance.payment_idempotency
                        WHERE idempotency_key = ? AND tpp_id = ? AND expires_at > ?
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
                tppId,
                Timestamp.from(now)
        ).stream().findFirst();
    }

    @Override
    public void save(IdempotencyRecord record) {
        PaymentResult result = record.result();
        jdbc.update("""
                INSERT INTO open_finance.payment_idempotency (
                    idempotency_key, tpp_id, request_hash, payment_id, consent_id,
                    payment_status, interaction_id, payment_created_at, created_at, expires_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (idempotency_key, tpp_id) DO UPDATE SET
                    request_hash = EXCLUDED.request_hash,
                    payment_id = EXCLUDED.payment_id,
                    consent_id = EXCLUDED.consent_id,
                    payment_status = EXCLUDED.payment_status,
                    interaction_id = EXCLUDED.interaction_id,
                    payment_created_at = EXCLUDED.payment_created_at,
                    created_at = EXCLUDED.created_at,
                    expires_at = EXCLUDED.expires_at
                WHERE open_finance.payment_idempotency.expires_at <= EXCLUDED.created_at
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
    }
}
