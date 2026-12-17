package com.bank.loan.infrastructure.external;

import com.bank.loan.application.BoundedAtomicLoanRestructuringIdempotencyStore;
import com.bank.loan.application.LoanRestructuringIdempotencyStore;
import com.bank.loan.application.dto.LoanResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Durable atomic PostgreSQL adapter for {@link LoanRestructuringIdempotencyStore}, with bounded atomic
 * fallback when no {@link EntityManager} is attached.
 */
@Component
public class JpaLoanRestructuringIdempotencyAdapter implements LoanRestructuringIdempotencyStore {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);
    private static final String INSERT_IF_ABSENT_SQL = """
        INSERT INTO loan_service.loan_restructuring_idempotency
            (scoped_key, fingerprint, status, response_json, created_at, expires_at)
        VALUES (?1, ?2, 'IN_PROGRESS', NULL, ?3, ?4)
        ON CONFLICT (scoped_key) DO NOTHING
        """;
    private static final String SELECT_FOR_UPDATE_SQL = """
        SELECT fingerprint, status, response_json, expires_at
        FROM loan_service.loan_restructuring_idempotency
        WHERE scoped_key = ?1
        FOR UPDATE
        """;
    private static final String COMPLETE_SQL = """
        UPDATE loan_service.loan_restructuring_idempotency
        SET status = 'COMPLETED', response_json = ?1, expires_at = ?2
        WHERE scoped_key = ?3 AND fingerprint = ?4
        """;
    private static final String RELEASE_SQL = """
        DELETE FROM loan_service.loan_restructuring_idempotency
        WHERE scoped_key = ?1 AND fingerprint = ?2 AND status = 'IN_PROGRESS'
        """;
    private static final String RECLAIM_EXPIRED_SQL = """
        UPDATE loan_service.loan_restructuring_idempotency
        SET fingerprint = ?1, status = 'IN_PROGRESS', response_json = NULL, expires_at = ?2
        WHERE scoped_key = ?3 AND expires_at < ?4
        """;

    @PersistenceContext
    private EntityManager entityManager;

    private final ObjectMapper objectMapper;
    private final BoundedAtomicLoanRestructuringIdempotencyStore fallbackStore =
        new BoundedAtomicLoanRestructuringIdempotencyStore();

    public JpaLoanRestructuringIdempotencyAdapter() {
        this.objectMapper = new ObjectMapper().findAndRegisterModules();
    }

    JpaLoanRestructuringIdempotencyAdapter(EntityManager entityManager) {
        this();
        this.entityManager = entityManager;
    }

    @Override
    public Reservation acquire(String scopedKey, String fingerprint) {
        if (entityManager == null) {
            return fallbackStore.acquire(scopedKey, fingerprint);
        }

        Instant now = Instant.now();
        Instant expiresAt = now.plus(DEFAULT_TTL);
        int inserted = entityManager.createNativeQuery(INSERT_IF_ABSENT_SQL)
            .setParameter(1, scopedKey)
            .setParameter(2, fingerprint)
            .setParameter(3, Timestamp.from(now))
            .setParameter(4, Timestamp.from(expiresAt))
            .executeUpdate();
        if (inserted == 1) {
            return Reservation.acquired();
        }

        Query select = entityManager.createNativeQuery(SELECT_FOR_UPDATE_SQL);
        select.setParameter(1, scopedKey);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = select.getResultList();
        if (rows.isEmpty()) {
            entityManager.createNativeQuery(INSERT_IF_ABSENT_SQL)
                .setParameter(1, scopedKey)
                .setParameter(2, fingerprint)
                .setParameter(3, Timestamp.from(now))
                .setParameter(4, Timestamp.from(expiresAt))
                .executeUpdate();
            return Reservation.acquired();
        }

        Object[] row = rows.get(0);
        String existingFingerprint = (String) row[0];
        String status = (String) row[1];
        String responseJson = (String) row[2];
        Instant rowExpiresAt = parseExpiry(row[3]);
        if (rowExpiresAt.isBefore(now)) {
            entityManager.createNativeQuery(RECLAIM_EXPIRED_SQL)
                .setParameter(1, fingerprint)
                .setParameter(2, Timestamp.from(expiresAt))
                .setParameter(3, scopedKey)
                .setParameter(4, Timestamp.from(now))
                .executeUpdate();
            return Reservation.acquired();
        }
        if (!fingerprint.equals(existingFingerprint)) {
            throw new IllegalStateException(
                "Idempotency-Key already bound to a different loan restructuring request");
        }
        if ("IN_PROGRESS".equals(status)) {
            throw new IllegalStateException(
                "Loan restructuring already in progress for Idempotency-Key");
        }
        return Reservation.replayOf(deserialize(responseJson));
    }

    @Override
    public void complete(String scopedKey, String fingerprint, LoanResponse response) {
        if (entityManager == null) {
            fallbackStore.complete(scopedKey, fingerprint, response);
            return;
        }
        entityManager.createNativeQuery(COMPLETE_SQL)
            .setParameter(1, serialize(response))
            .setParameter(2, Timestamp.from(Instant.now().plus(DEFAULT_TTL)))
            .setParameter(3, scopedKey)
            .setParameter(4, fingerprint)
            .executeUpdate();
    }

    @Override
    public void release(String scopedKey, String fingerprint) {
        if (entityManager == null) {
            fallbackStore.release(scopedKey, fingerprint);
            return;
        }
        entityManager.createNativeQuery(RELEASE_SQL)
            .setParameter(1, scopedKey)
            .setParameter(2, fingerprint)
            .executeUpdate();
    }

    @Override
    public void releaseRolledBack(String scopedKey, String fingerprint) {
        if (entityManager == null) {
            fallbackStore.releaseRolledBack(scopedKey, fingerprint);
        }
    }

    private Instant parseExpiry(Object value) {
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt.toInstant(ZoneOffset.UTC);
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException("Unsupported expires_at column type: " + value);
    }

    private String serialize(LoanResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize restructuring response for idempotency store", e);
        }
    }

    private LoanResponse deserialize(String json) {
        try {
            return objectMapper.readValue(json, LoanResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize restructuring response from idempotency store", e);
        }
    }
}
