package com.bank.loan.infrastructure.external;

import com.bank.loan.application.BoundedAtomicBureauIdempotencyStore;
import com.bank.loan.application.BureauScoringIdempotencyStore;
import com.bank.loan.application.dto.BureauScoreResponse;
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
 * Durable atomic PostgreSQL adapter for {@link BureauScoringIdempotencyStore}, with bounded atomic fallback
 * when no {@link EntityManager} is attached.
 */
@Component
public class JpaBureauScoringIdempotencyAdapter implements BureauScoringIdempotencyStore {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);
    private static final String INSERT_IF_ABSENT_SQL = """
        INSERT INTO loan_service.bureau_scoring_idempotency
            (scoped_key, fingerprint, status, response_json, created_at, expires_at)
        VALUES (?1, ?2, 'IN_PROGRESS', NULL, ?3, ?4)
        ON CONFLICT (scoped_key) DO NOTHING
        """;
    private static final String SELECT_FOR_UPDATE_SQL = """
        SELECT fingerprint, status, response_json, expires_at
        FROM loan_service.bureau_scoring_idempotency
        WHERE scoped_key = ?1
        FOR UPDATE
        """;
    private static final String COMPLETE_SQL = """
        UPDATE loan_service.bureau_scoring_idempotency
        SET status = 'COMPLETED', response_json = ?1, expires_at = ?2
        WHERE scoped_key = ?3 AND fingerprint = ?4
        """;
    private static final String RELEASE_SQL = """
        DELETE FROM loan_service.bureau_scoring_idempotency
        WHERE scoped_key = ?1 AND fingerprint = ?2 AND status = 'IN_PROGRESS'
        """;
    private static final String RECLAIM_EXPIRED_SQL = """
        UPDATE loan_service.bureau_scoring_idempotency
        SET fingerprint = ?1, status = 'IN_PROGRESS', response_json = NULL, expires_at = ?2
        WHERE scoped_key = ?3 AND expires_at < ?4
        """;

    @PersistenceContext
    private EntityManager entityManager;

    private final ObjectMapper objectMapper;
    private final BoundedAtomicBureauIdempotencyStore fallbackStore = new BoundedAtomicBureauIdempotencyStore();

    public JpaBureauScoringIdempotencyAdapter() {
        this.objectMapper = new ObjectMapper().findAndRegisterModules();
    }

    JpaBureauScoringIdempotencyAdapter(EntityManager entityManager) {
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
                "Idempotency-Key already bound to a different bureau scoring request");
        }
        if ("IN_PROGRESS".equals(status)) {
            throw new IllegalStateException(
                "Bureau credit scoring already in progress for Idempotency-Key");
        }
        return Reservation.replayOf(deserialize(responseJson));
    }

    @Override
    public void complete(String scopedKey, String fingerprint, BureauScoreResponse response) {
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

    private static Instant parseExpiry(Object raw) {
        if (raw instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (raw instanceof Instant instant) {
            return instant;
        }
        if (raw instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (raw instanceof LocalDateTime ldt) {
            return ldt.toInstant(ZoneOffset.UTC);
        }
        throw new IllegalStateException(
            "Unexpected expires_at column type: " + (raw != null ? raw.getClass() : "null"));
    }

    private String serialize(BureauScoreResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to serialize bureau idempotency response", e);
        }
    }

    private BureauScoreResponse deserialize(String json) {
        try {
            return objectMapper.readValue(json, BureauScoreResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to deserialize bureau idempotency response", e);
        }
    }
}
