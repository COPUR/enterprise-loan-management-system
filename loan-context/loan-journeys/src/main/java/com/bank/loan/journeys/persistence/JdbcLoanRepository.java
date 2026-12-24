package com.bank.loan.journeys.persistence;

import com.bank.loan.domain.InstallmentStatus;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanApprovedEvent;
import com.bank.loan.domain.LoanCancelledEvent;
import com.bank.loan.domain.LoanCreatedEvent;
import com.bank.loan.domain.LoanDisbursedEvent;
import com.bank.loan.domain.LoanFullyPaidEvent;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanInstallment;
import com.bank.loan.domain.LoanPaymentMadeEvent;
import com.bank.loan.domain.LoanRejectedEvent;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanRestructuredEvent;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.LoanTerm;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.MDC;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
@Primary
public class JdbcLoanRepository implements LoanRepository {

    private static final Map<Class<? extends DomainEvent>, String> EVENT_TOPICS = Map.of(
        LoanCreatedEvent.class, "evt.ln.loan.created.v1",
        LoanApprovedEvent.class, "evt.ln.loan.approved.v1",
        LoanRejectedEvent.class, "evt.ln.loan.rejected.v1",
        LoanDisbursedEvent.class, "evt.ln.loan.disbursed.v1",
        LoanPaymentMadeEvent.class, "evt.ln.loan.payment-made.v1",
        LoanFullyPaidEvent.class, "evt.ln.loan.fully-paid.v1",
        LoanCancelledEvent.class, "evt.ln.loan.cancelled.v1",
        LoanRestructuredEvent.class, "evt.ln.loan.restructured.v1"
    );

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public JdbcLoanRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public Loan save(Loan loan) {
        long expectedVersion = loan.getVersion() != null ? loan.getVersion() : 0L;
        MapSqlParameterSource params = new MapSqlParameterSource()
            .addValue("loanId", loan.getId().getValue())
            .addValue("customerId", loan.getCustomerId().getValue())
            .addValue("principalAmount", loan.getPrincipalAmount().getAmount())
            .addValue("currency", loan.getPrincipalAmount().getCurrency().getCurrencyCode())
            .addValue("annualInterestRate", loan.getInterestRate().getAnnualRate())
            .addValue("termMonths", loan.getLoanTerm().getMonths())
            .addValue("status", loan.getStatus().name())
            .addValue("applicationDate", Date.valueOf(loan.getApplicationDate()))
            .addValue("approvalDate", toSqlDate(loan.getApprovalDate()))
            .addValue("disbursementDate", toSqlDate(loan.getDisbursementDate()))
            .addValue("maturityDate", toSqlDate(loan.getMaturityDate()))
            .addValue("outstandingBalance", loan.getOutstandingBalance().getAmount())
            .addValue("restructuredPrincipal",
                loan.getRestructuredPrincipal() != null ? loan.getRestructuredPrincipal().getAmount() : null)
            .addValue("createdAt", Timestamp.valueOf(loan.getCreatedAt()))
            .addValue("updatedAt", Timestamp.valueOf(loan.getUpdatedAt()))
            .addValue("expectedVersion", expectedVersion);

        int inserted = jdbc.update("""
            INSERT INTO loan_service.loans (
                loan_id, customer_id, principal_amount, currency, annual_interest_rate, term_months,
                status, application_date, approval_date, disbursement_date, maturity_date,
                outstanding_balance, restructured_principal, created_at, updated_at, version
            ) VALUES (
                :loanId, :customerId, :principalAmount, :currency, :annualInterestRate, :termMonths,
                :status, :applicationDate, :approvalDate, :disbursementDate, :maturityDate,
                :outstandingBalance, :restructuredPrincipal, :createdAt, :updatedAt, 0
            )
            ON CONFLICT (loan_id) DO NOTHING
            """, params);

        if (inserted == 0) {
            int updated = jdbc.update("""
                UPDATE loan_service.loans SET
                    annual_interest_rate = :annualInterestRate,
                    term_months = :termMonths,
                    status = :status,
                    approval_date = :approvalDate,
                    disbursement_date = :disbursementDate,
                    maturity_date = :maturityDate,
                    outstanding_balance = :outstandingBalance,
                    restructured_principal = :restructuredPrincipal,
                    updated_at = :updatedAt,
                    version = version + 1
                WHERE loan_id = :loanId AND version = :expectedVersion
                """, params);
            if (updated == 0) {
                throw new OptimisticLockingFailureException(
                    "Optimistic lock conflict updating loan " + loan.getId().getValue()
                );
            }
            loan.setVersion(expectedVersion + 1L);
        } else {
            loan.setVersion(0L);
        }

        jdbc.update(
            "DELETE FROM loan_service.loan_installments WHERE loan_id = :loanId",
            new MapSqlParameterSource("loanId", loan.getId().getValue())
        );
        for (LoanInstallment installment : loan.getInstallments()) {
            jdbc.update("""
                INSERT INTO loan_service.loan_installments (
                    loan_id, installment_number, customer_id, amount, currency,
                    due_date, paid_amount, paid_date, status
                ) VALUES (
                    :loanId, :installmentNumber, :customerId, :amount, :currency,
                    :dueDate, :paidAmount, :paidDate, :status
                )
                """, new MapSqlParameterSource()
                .addValue("loanId", installment.getLoanId().getValue())
                .addValue("installmentNumber", installment.getInstallmentNumber())
                .addValue("customerId", installment.getCustomerId().getValue())
                .addValue("amount", installment.getAmount().getAmount())
                .addValue("currency", installment.getAmount().getCurrency().getCurrencyCode())
                .addValue("dueDate", Date.valueOf(installment.getDueDate()))
                .addValue("paidAmount", installment.getPaidAmount().getAmount())
                .addValue("paidDate", installment.getPaidDate() != null ? Timestamp.valueOf(installment.getPaidDate()) : null)
                .addValue("status", installment.getStatus().name()));
        }

        appendOutboxEvents(loan);
        loan.clearDomainEvents();
        return loan;
    }

    @Override
    public Optional<Loan> findById(LoanId loanId) {
        return jdbc.query(
            "SELECT * FROM loan_service.loans WHERE loan_id = :loanId",
            new MapSqlParameterSource("loanId", loanId.getValue()),
            (rs, rowNum) -> mapLoan(rs)
        ).stream().findFirst();
    }

    @Override
    public List<Loan> findByCustomerId(CustomerId customerId) {
        return jdbc.query(
            "SELECT * FROM loan_service.loans WHERE customer_id = :customerId ORDER BY created_at DESC",
            new MapSqlParameterSource("customerId", customerId.getValue()),
            (rs, rowNum) -> mapLoan(rs)
        );
    }

    @Override
    public List<Loan> findByStatus(LoanStatus status) {
        return jdbc.query(
            "SELECT * FROM loan_service.loans WHERE status = :status ORDER BY updated_at DESC",
            new MapSqlParameterSource("status", status.name()),
            (rs, rowNum) -> mapLoan(rs)
        );
    }

    @Override
    public boolean existsById(LoanId loanId) {
        Integer count = jdbc.queryForObject(
            "SELECT count(*) FROM loan_service.loans WHERE loan_id = :loanId",
            new MapSqlParameterSource("loanId", loanId.getValue()),
            Integer.class
        );
        return count != null && count > 0;
    }

    @Override
    @Transactional
    public void delete(Loan loan) {
        jdbc.update(
            "DELETE FROM loan_service.loans WHERE loan_id = :loanId",
            new MapSqlParameterSource("loanId", loan.getId().getValue())
        );
    }

    @Override
    public List<Loan> findOverdueLoans() {
        return jdbc.query(
            """
            SELECT * FROM loan_service.loans
            WHERE status IN ('DISBURSED', 'ACTIVE', 'RESTRUCTURED')
              AND maturity_date < CURRENT_DATE
              AND outstanding_balance > 0
            ORDER BY maturity_date ASC
            """,
            Map.of(),
            (rs, rowNum) -> mapLoan(rs)
        );
    }

    private Loan mapLoan(ResultSet rs) throws SQLException {
        String loanIdValue = rs.getString("loan_id");
        String currencyCode = rs.getString("currency").trim();
        Currency currency = Currency.getInstance(currencyCode);
        List<LoanInstallment> installments = jdbc.query(
            """
            SELECT * FROM loan_service.loan_installments
            WHERE loan_id = :loanId
            ORDER BY installment_number ASC
            """,
            new MapSqlParameterSource("loanId", loanIdValue),
            (instRs, idx) -> {
                Currency instCurrency = Currency.getInstance(instRs.getString("currency").trim());
                Timestamp paidAt = instRs.getTimestamp("paid_date");
                return LoanInstallment.rehydrate(
                    LoanId.of(instRs.getString("loan_id")),
                    CustomerId.of(instRs.getString("customer_id")),
                    instRs.getInt("installment_number"),
                    Money.of(instRs.getBigDecimal("amount"), instCurrency),
                    instRs.getDate("due_date").toLocalDate(),
                    Money.of(instRs.getBigDecimal("paid_amount"), instCurrency),
                    paidAt != null ? paidAt.toLocalDateTime() : null,
                    InstallmentStatus.valueOf(instRs.getString("status"))
                );
            }
        );
        BigDecimal restructuredPrincipalAmount = rs.getBigDecimal("restructured_principal");
        Money restructuredPrincipal = restructuredPrincipalAmount != null
            ? Money.of(restructuredPrincipalAmount, currency)
            : null;
        return Loan.rehydrate(
            LoanId.of(loanIdValue),
            CustomerId.of(rs.getString("customer_id")),
            Money.of(rs.getBigDecimal("principal_amount"), currency),
            InterestRate.of(rs.getBigDecimal("annual_interest_rate")),
            LoanTerm.ofMonths(rs.getInt("term_months")),
            LoanStatus.valueOf(rs.getString("status")),
            rs.getDate("application_date").toLocalDate(),
            toLocalDate(rs.getDate("approval_date")),
            toLocalDate(rs.getDate("disbursement_date")),
            toLocalDate(rs.getDate("maturity_date")),
            Money.of(rs.getBigDecimal("outstanding_balance"), currency),
            installments,
            rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("updated_at").toLocalDateTime(),
            rs.getLong("version"),
            restructuredPrincipal
        );
    }

    private void appendOutboxEvents(Loan loan) {
        String correlationId = MDC.get("correlation_id");
        String traceparent = MDC.get("traceparent");
        for (DomainEvent event : loan.getDomainEvents()) {
            UUID eventId = UUID.fromString(event.getEventId());
            jdbc.update("""
                INSERT INTO loan_service.event_outbox (
                    id, idempotency_key, aggregate_type, aggregate_id, event_type,
                    topic_name, payload, correlation_id, traceparent, occurred_at
                ) VALUES (
                    :id, :idempotencyKey, 'loan', :aggregateId, :eventType,
                    :topicName, CAST(:payload AS jsonb), :correlationId, :traceparent, :occurredAt
                )
                ON CONFLICT (idempotency_key) DO NOTHING
                """, new MapSqlParameterSource()
                .addValue("id", eventId)
                .addValue("idempotencyKey", eventId)
                .addValue("aggregateId", loan.getId().getValue())
                .addValue("eventType", event.getEventType())
                .addValue("topicName", resolveTopic(event))
                .addValue("payload", serializePayload(event))
                .addValue("correlationId", correlationId != null ? correlationId : event.getEventId())
                .addValue("traceparent", traceparent)
                .addValue("occurredAt", Timestamp.from(event.getOccurredOn())));
        }
    }

    private String resolveTopic(DomainEvent event) {
        return EVENT_TOPICS.getOrDefault(event.getClass(), "evt.ln.loan.domain-event.v1");
    }

    private String serializePayload(DomainEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", event.getEventId());
        body.put("eventType", event.getEventType());
        body.put("occurredAt", event.getOccurredOn().toString());
        switch (event) {
            case LoanCreatedEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("principalAmount", moneyMap(e.getPrincipalAmount()));
            }
            case LoanApprovedEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("principalAmount", moneyMap(e.getPrincipalAmount()));
            }
            case LoanDisbursedEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("principalAmount", moneyMap(e.getPrincipalAmount()));
                body.put("disbursementDate", e.getDisbursementDate().toString());
            }
            case LoanPaymentMadeEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("paymentAmount", moneyMap(e.getPaymentAmount()));
                body.put("newBalance", moneyMap(e.getNewBalance()));
            }
            case LoanFullyPaidEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                if (e.getReleasedAmount() != null) {
                    body.put("releasedAmount", moneyMap(e.getReleasedAmount()));
                }
            }
            case LoanRestructuredEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("newInterestRate", e.getNewInterestRate().getAnnualRate());
                body.put("newTermMonths", e.getNewTermMonths());
                body.put("outstandingBalance", moneyMap(e.getOutstandingBalance()));
                body.put("reason", e.getReason());
            }
            case LoanRejectedEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("reason", e.getReason());
            }
            case LoanCancelledEvent e -> {
                body.put("loanId", e.getLoanId().getValue());
                body.put("customerId", e.getCustomerId().getValue());
                body.put("reason", e.getReason());
            }
            default -> {
            }
        }
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize loan domain event", ex);
        }
    }

    private static Map<String, Object> moneyMap(Money money) {
        return Map.of(
            "amount", money.getAmount(),
            "currency", money.getCurrency().getCurrencyCode()
        );
    }

    private static Date toSqlDate(LocalDate value) {
        return value != null ? Date.valueOf(value) : null;
    }

    private static LocalDate toLocalDate(Date value) {
        return value != null ? value.toLocalDate() : null;
    }
}
