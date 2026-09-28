package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class JdbcPaymentIdempotencyAdapterTest {

    @Test
    void shouldLockSaveAndMapDurableIdempotencyResult() throws Exception {
        ResultSet resultSet = resultSet();
        MappingJdbcTemplate jdbc = new MappingJdbcTemplate(resultSet);
        JdbcPaymentIdempotencyAdapter adapter = new JdbcPaymentIdempotencyAdapter(jdbc);
        IdempotencyRecord record = record();

        adapter.acquireProcessingLock("KEY-1", "TPP-1");
        adapter.save(record);

        assertThat(jdbc.locked).isTrue();
        assertThat(jdbc.updated).isTrue();
        assertThat(adapter.find("KEY-1", "TPP-1", Instant.parse("2026-08-02T10:00:00Z")))
                .contains(record);

        jdbc.resultSet = null;
        assertThat(adapter.find("MISSING", "TPP-1", Instant.parse("2026-08-02T10:00:00Z")))
                .isEmpty();
    }

    @Test
    void shouldReturnExpiredBindingSoReplayOrConflictIsDeterministic() throws Exception {
        MappingJdbcTemplate jdbc = new MappingJdbcTemplate(resultSet());
        JdbcPaymentIdempotencyAdapter adapter = new JdbcPaymentIdempotencyAdapter(jdbc);
        IdempotencyRecord record = record();
        Instant afterRetentionFloor = record.expiresAt().plusSeconds(3_600);

        assertThat(adapter.find("KEY-1", "TPP-1", afterRetentionFloor)).contains(record);
        assertThat(jdbc.queryArgs)
                .as("the durable binding is looked up by (idempotency_key, tpp_id) only, never by expiry")
                .containsExactly("KEY-1", "TPP-1");
    }

    @Test
    void shouldFailClosedWhenInsertDoesNotBindTheKey() throws Exception {
        MappingJdbcTemplate jdbc = new MappingJdbcTemplate(resultSet());
        jdbc.updateCount = 0;
        JdbcPaymentIdempotencyAdapter adapter = new JdbcPaymentIdempotencyAdapter(jdbc);

        assertThatThrownBy(() -> adapter.save(record()))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");
    }

    @Test
    void shouldLockOnUnambiguousScopeKey() throws Exception {
        MappingJdbcTemplate jdbc = new MappingJdbcTemplate(resultSet());
        JdbcPaymentIdempotencyAdapter adapter = new JdbcPaymentIdempotencyAdapter(jdbc);

        adapter.acquireProcessingLock("c", "a:b");
        List<Object> colonInTpp = jdbc.lockArgs;
        adapter.acquireProcessingLock("b:c", "a");
        List<Object> colonInKey = jdbc.lockArgs;

        assertThat(colonInTpp).containsExactly("3:a:b:c");
        assertThat(colonInKey).containsExactly("1:a:b:c");
    }

    private static ResultSet resultSet() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        IdempotencyRecord record = record();
        when(resultSet.getString("idempotency_key")).thenReturn(record.idempotencyKey());
        when(resultSet.getString("tpp_id")).thenReturn(record.tppId());
        when(resultSet.getString("request_hash")).thenReturn(record.requestHash());
        when(resultSet.getString("payment_id")).thenReturn(record.result().paymentId());
        when(resultSet.getString("consent_id")).thenReturn(record.result().consentId());
        when(resultSet.getString("payment_status")).thenReturn(record.result().status().name());
        when(resultSet.getString("interaction_id")).thenReturn(record.result().interactionId());
        when(resultSet.getTimestamp("payment_created_at")).thenReturn(Timestamp.from(record.result().createdAt()));
        when(resultSet.getTimestamp("created_at")).thenReturn(Timestamp.from(record.createdAt()));
        when(resultSet.getTimestamp("expires_at")).thenReturn(Timestamp.from(record.expiresAt()));
        return resultSet;
    }

    private static IdempotencyRecord record() {
        Instant createdAt = Instant.parse("2026-08-02T10:00:00Z");
        return new IdempotencyRecord(
                "KEY-1", "TPP-1", "HASH-1",
                new PaymentResult(
                        "PAY-1", "CONSENT-1", PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                        "CORR-1", createdAt, false
                ),
                createdAt,
                createdAt.plusSeconds(300)
        );
    }

    private static final class MappingJdbcTemplate extends JdbcTemplate {
        private ResultSet resultSet;
        private boolean locked;
        private boolean updated;
        private int updateCount = 1;
        private List<Object> queryArgs = List.of();
        private List<Object> lockArgs = List.of();

        private MappingJdbcTemplate(ResultSet resultSet) {
            this.resultSet = resultSet;
        }

        @Override
        public void query(String sql, RowCallbackHandler rowCallbackHandler, Object... args) {
            locked = true;
            lockArgs = List.of(args);
        }

        @Override
        public int update(String sql, Object... args) {
            updated = true;
            return updateCount;
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... args) {
            queryArgs = List.of(args);
            if (resultSet == null) {
                return List.of();
            }
            try {
                return List.of(rowMapper.mapRow(resultSet, 0));
            } catch (java.sql.SQLException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}
