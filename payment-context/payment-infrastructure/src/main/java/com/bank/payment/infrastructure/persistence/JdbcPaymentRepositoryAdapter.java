package com.bank.payment.infrastructure.persistence;

import com.bank.payment.domain.AccountId;
import com.bank.payment.domain.Payment;
import com.bank.payment.domain.PaymentId;
import com.bank.payment.domain.PaymentRepository;
import com.bank.payment.domain.PaymentStatus;
import com.bank.payment.domain.PaymentType;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;

@Repository
@Profile("!test & !local-in-memory")
public class JdbcPaymentRepositoryAdapter implements PaymentRepository {

    private static final String COLUMNS = """
        payment_id, customer_id, from_account_id, to_account_id, amount, fee, currency,
        payment_type, status, description, failure_reason, created_at, completed_at, updated_at, version
        """;
    private final NamedParameterJdbcTemplate jdbc;

    public JdbcPaymentRepositoryAdapter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Payment save(Payment payment) {
        MapSqlParameterSource parameters = parameters(payment);
        jdbc.update("""
            INSERT INTO payment_processing.payment_transfers (
                payment_id, customer_id, from_account_id, to_account_id, amount, fee, currency,
                payment_type, status, description, failure_reason, created_at, completed_at, updated_at, version
            ) VALUES (
                :paymentId, :customerId, :fromAccountId, :toAccountId, :amount, :fee, :currency,
                :paymentType, :status, :description, :failureReason, :createdAt, :completedAt, :updatedAt, :version
            )
            ON CONFLICT (payment_id) DO UPDATE SET
                status = EXCLUDED.status, failure_reason = EXCLUDED.failure_reason,
                completed_at = EXCLUDED.completed_at, updated_at = EXCLUDED.updated_at,
                version = EXCLUDED.version
            """, parameters);
        return payment;
    }

    @Override
    public Optional<Payment> findById(PaymentId paymentId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_processing.payment_transfers WHERE payment_id = :id",
            new MapSqlParameterSource("id", paymentId.getValue()), this::map).stream().findFirst();
    }

    @Override
    public List<Payment> findAll() {
        throw new UnsupportedOperationException("Unbounded payment reads are forbidden; use search");
    }

    @Override
    public List<Payment> findByCustomerId(CustomerId customerId) {
        return bounded("customer_id = :value", customerId.getValue());
    }

    @Override
    public List<Payment> findByStatus(PaymentStatus status) {
        return bounded("status = :value", status.name());
    }

    @Override
    public List<Payment> findByDateRange(LocalDate startDate, LocalDate endDate) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
            .addValue("start", startDate.atStartOfDay())
            .addValue("end", endDate.plusDays(1).atStartOfDay());
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_processing.payment_transfers "
            + "WHERE created_at >= :start AND created_at < :end ORDER BY created_at DESC LIMIT 1000", parameters, this::map);
    }

    @Override
    public List<Payment> findByFromAccountId(AccountId accountId) {
        return bounded("from_account_id = :value", accountId.getValue());
    }

    @Override
    public List<Payment> findByToAccountId(AccountId accountId) {
        return bounded("to_account_id = :value", accountId.getValue());
    }

    @Override
    public boolean existsById(PaymentId paymentId) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM payment_processing.payment_transfers WHERE payment_id = :id",
            new MapSqlParameterSource("id", paymentId.getValue()), Long.class);
        return count != null && count > 0;
    }

    @Override
    public void delete(Payment payment) {
        jdbc.update("DELETE FROM payment_processing.payment_transfers WHERE payment_id = :id",
            new MapSqlParameterSource("id", payment.getId().getValue()));
    }

    @Override
    public List<Payment> findFailedPayments() {
        return findByStatus(PaymentStatus.FAILED);
    }

    @Override
    public List<Payment> findPendingPaymentsOlderThan(int hours) {
        if (hours < 0) {
            throw new IllegalArgumentException("Hours must be >= 0");
        }
        LocalDateTime threshold = LocalDateTime.now().minusHours(hours);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
            .addValue("status", PaymentStatus.PENDING.name())
            .addValue("threshold", threshold);
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_processing.payment_transfers "
            + "WHERE status = :status AND created_at < :threshold ORDER BY created_at LIMIT 1000", parameters, this::map);
    }

    @Override
    public PaymentSearchResult search(PaymentSearchCriteria criteria, PaymentPageRequest pageRequest) {
        List<String> predicates = new ArrayList<>();
        MapSqlParameterSource parameters = new MapSqlParameterSource();
        add(predicates, parameters, "customer_id = :customerId", "customerId", criteria.customerId());
        add(predicates, parameters, "status = :status", "status", criteria.status() == null ? null : criteria.status().name());
        add(predicates, parameters, "from_account_id = :fromAccountId", "fromAccountId", criteria.fromAccountId());
        add(predicates, parameters, "to_account_id = :toAccountId", "toAccountId", criteria.toAccountId());
        add(predicates, parameters, "amount >= :minAmount", "minAmount", criteria.minAmount());
        add(predicates, parameters, "amount <= :maxAmount", "maxAmount", criteria.maxAmount());
        add(predicates, parameters, "created_at >= :startDate", "startDate", criteria.startDate());
        add(predicates, parameters, "created_at <= :endDate", "endDate", criteria.endDate());
        String where = predicates.isEmpty() ? "" : " WHERE " + String.join(" AND ", predicates);

        Long total = jdbc.queryForObject("SELECT count(*) FROM payment_processing.payment_transfers" + where,
            parameters, Long.class);
        parameters.addValue("limit", pageRequest.size()).addValue("offset", pageRequest.offset());
        List<Payment> content = jdbc.query("SELECT " + COLUMNS + " FROM payment_processing.payment_transfers" + where
            + " ORDER BY created_at DESC, payment_id ASC LIMIT :limit OFFSET :offset", parameters, this::map);
        return new PaymentSearchResult(content, total == null ? 0 : total, pageRequest.page(), pageRequest.size());
    }

    private List<Payment> bounded(String predicate, Object value) {
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_processing.payment_transfers WHERE " + predicate
            + " ORDER BY created_at DESC LIMIT 1000", new MapSqlParameterSource("value", value), this::map);
    }

    private Payment map(ResultSet row, int ignored) throws SQLException {
        Currency currency = Currency.getInstance(row.getString("currency"));
        return Payment.rehydrate(
            PaymentId.of(row.getString("payment_id")),
            CustomerId.of(row.getString("customer_id")),
            nullableAccount(row.getString("from_account_id")),
            nullableAccount(row.getString("to_account_id")),
            Money.of(row.getBigDecimal("amount"), currency),
            Money.of(row.getBigDecimal("fee"), currency),
            PaymentType.valueOf(row.getString("payment_type")),
            PaymentStatus.valueOf(row.getString("status")),
            row.getString("description"),
            row.getString("failure_reason"),
            row.getTimestamp("created_at").toLocalDateTime(),
            row.getTimestamp("completed_at") == null ? null : row.getTimestamp("completed_at").toLocalDateTime(),
            row.getTimestamp("updated_at").toLocalDateTime(),
            row.getLong("version")
        );
    }

    private static AccountId nullableAccount(String value) {
        return value == null ? null : AccountId.of(value);
    }

    private static MapSqlParameterSource parameters(Payment payment) {
        return new MapSqlParameterSource()
            .addValue("paymentId", payment.getId().getValue())
            .addValue("customerId", payment.getCustomerId().getValue())
            .addValue("fromAccountId", payment.getFromAccountId() == null ? null : payment.getFromAccountId().getValue())
            .addValue("toAccountId", payment.getToAccountId() == null ? null : payment.getToAccountId().getValue())
            .addValue("amount", payment.getAmount().getAmount())
            .addValue("fee", payment.getFee() == null ? java.math.BigDecimal.ZERO : payment.getFee().getAmount())
            .addValue("currency", payment.getAmount().getCurrency().getCurrencyCode())
            .addValue("paymentType", payment.getPaymentType().name())
            .addValue("status", payment.getStatus().name())
            .addValue("description", payment.getDescription())
            .addValue("failureReason", payment.getFailureReason())
            .addValue("createdAt", payment.getCreatedAt())
            .addValue("completedAt", payment.getCompletedAt())
            .addValue("updatedAt", payment.getUpdatedAt())
            .addValue("version", payment.getVersion());
    }

    private static void add(List<String> predicates, MapSqlParameterSource parameters,
                            String predicate, String name, Object value) {
        if (value != null) {
            predicates.add(predicate);
            parameters.addValue(name, value);
        }
    }
}
