package com.bank.payment.infrastructure.persistence;

import com.bank.payment.domain.Payment;
import com.bank.payment.domain.PaymentRepository;
import com.bank.payment.domain.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcPaymentRepositoryAdapterTest {

    @Test
    void searchShouldPushPredicatesOrderingAndBoundsIntoPostgres() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class))).thenReturn(42L);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class),
            org.mockito.ArgumentMatchers.<RowMapper<Payment>>any())).thenReturn(List.of());
        JdbcPaymentRepositoryAdapter repository = new JdbcPaymentRepositoryAdapter(jdbc);
        PaymentRepository.PaymentSearchCriteria criteria = new PaymentRepository.PaymentSearchCriteria(
            "CUST-1", PaymentStatus.PENDING, "ACC-1", "ACC-2",
            BigDecimal.ONE, BigDecimal.TEN, null, null
        );

        PaymentRepository.PaymentSearchResult result = repository.search(
            criteria, new PaymentRepository.PaymentPageRequest(2, 25)
        );

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).query(sql.capture(), parameters.capture(),
            org.mockito.ArgumentMatchers.<RowMapper<Payment>>any());
        assertThat(sql.getValue()).contains("WHERE customer_id = :customerId")
            .contains("ORDER BY created_at DESC, payment_id ASC LIMIT :limit OFFSET :offset");
        assertThat(parameters.getValue().getValue("limit")).isEqualTo(25);
        assertThat(parameters.getValue().getValue("offset")).isEqualTo(50L);
        assertThat(result.total()).isEqualTo(42);
    }

    @Test
    void shouldForbidUnboundedReadsAndInvalidRetryWindows() {
        JdbcPaymentRepositoryAdapter repository = new JdbcPaymentRepositoryAdapter(
            mock(NamedParameterJdbcTemplate.class)
        );

        assertThatThrownBy(repository::findAll).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> repository.findPendingPaymentsOlderThan(-1))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
