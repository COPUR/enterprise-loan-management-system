package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class JdbcPaymentTransactionAdapterTest {

    @Test
    void shouldSaveAndMapPaymentRows() throws Exception {
        ResultSet resultSet = paymentResultSet();
        MappingJdbcTemplate jdbc = new MappingJdbcTemplate(resultSet);
        JdbcPaymentTransactionAdapter adapter = new JdbcPaymentTransactionAdapter(jdbc);
        PaymentTransaction payment = payment();

        assertThat(adapter.save(payment)).isSameAs(payment);
        assertThat(jdbc.updated).isTrue();
        assertThat(adapter.findByPaymentId("PAY-1")).contains(payment);

        jdbc.resultSet = null;
        assertThat(adapter.findByPaymentId("MISSING")).isEmpty();
    }

    private static ResultSet paymentResultSet() throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getString("payment_id")).thenReturn("PAY-1");
        when(resultSet.getString("consent_id")).thenReturn("CONSENT-1");
        when(resultSet.getString("tpp_id")).thenReturn("TPP-1");
        when(resultSet.getString("idempotency_key")).thenReturn("KEY-1");
        when(resultSet.getString("status")).thenReturn(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS.name());
        when(resultSet.getString("debtor_account_id")).thenReturn("DEBTOR-1");
        when(resultSet.getString("creditor_account_identification")).thenReturn("AE120001000000123456789");
        when(resultSet.getBigDecimal("amount")).thenReturn(new BigDecimal("100"));
        when(resultSet.getString("currency")).thenReturn("AED");
        when(resultSet.getObject("requested_execution_date", LocalDate.class)).thenReturn(null);
        when(resultSet.getTimestamp("created_at")).thenReturn(Timestamp.from(Instant.parse("2026-08-02T10:00:00Z")));
        when(resultSet.getTimestamp("updated_at")).thenReturn(Timestamp.from(Instant.parse("2026-08-02T10:00:00Z")));
        return resultSet;
    }

    private static PaymentTransaction payment() {
        Instant now = Instant.parse("2026-08-02T10:00:00Z");
        return new PaymentTransaction(
                "PAY-1", "CONSENT-1", "TPP-1", "KEY-1",
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                "DEBTOR-1", "AE120001000000123456789", new BigDecimal("100"), "AED",
                null, now, now
        );
    }

    private static final class MappingJdbcTemplate extends JdbcTemplate {
        private ResultSet resultSet;
        private boolean updated;

        private MappingJdbcTemplate(ResultSet resultSet) {
            this.resultSet = resultSet;
        }

        @Override
        public int update(String sql, Object... args) {
            updated = true;
            return 1;
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... args) {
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
