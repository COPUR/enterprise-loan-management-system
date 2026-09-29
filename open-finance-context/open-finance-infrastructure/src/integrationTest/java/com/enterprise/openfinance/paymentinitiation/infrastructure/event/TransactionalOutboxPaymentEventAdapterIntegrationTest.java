package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxEntity;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxJpaRepository;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JpaPaymentTransactionAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.PaymentTransactionJpaEntity;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.PaymentTransactionJpaRepository;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.IdempotentKafkaMessageExecutor;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.JdbcEventInbox;
import com.enterprise.openfinance.paymentinitiation.support.RequireDockerInCi;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@Tag("integration")
@SpringBootTest(
        classes = TransactionalOutboxPaymentEventAdapterIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "open-finance.persistence.mode=jpa",
                "spring.cloud.bootstrap.enabled=false",
                "spring.cloud.config.enabled=false",
                "spring.flyway.locations=classpath:db/migration/openfinance",
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.jpa.open-in-view=false"
        }
)
class TransactionalOutboxPaymentEventAdapterIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:15-alpine")
                    .withDatabaseName("openfinance")
                    .withUsername("openfinance")
                    .withPassword("openfinance");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private PaymentTransactionPort paymentAdapter;

    @Autowired
    private PaymentEventPort outboxAdapter;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private IdempotentKafkaMessageExecutor idempotentMessages;

    @Test
    void shouldCommitPaymentAggregateAndOutboxEntityAtomicallyWithoutKafka() {
        PaymentTransaction payment = payment("PAY-COMMIT");

        transactions.executeWithoutResult(status -> {
            paymentAdapter.save(payment);
            outboxAdapter.publishSubmitted(payment.submittedEvent());
        });

        assertThat(count("open_finance.payment_transaction", "payment_id", payment.paymentId())).isOne();
        assertThat(count("open_finance.event_outbox", "aggregate_id", payment.paymentId())).isOne();
        assertThat(jdbc.queryForObject(
                "SELECT payload ->> 'paymentId' FROM open_finance.event_outbox WHERE aggregate_id = ?",
                String.class,
                payment.paymentId()
        )).isEqualTo(payment.paymentId());
        assertThat(jdbc.queryForObject(
                "SELECT traceparent FROM open_finance.event_outbox WHERE aggregate_id = ?",
                String.class,
                payment.paymentId()
        )).isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(jdbc.queryForObject(
                "SELECT id = idempotency_key FROM open_finance.event_outbox WHERE aggregate_id = ?",
                Boolean.class,
                payment.paymentId()
        )).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT pg_typeof(payload)::text FROM open_finance.event_outbox WHERE aggregate_id = ?",
                String.class,
                payment.paymentId()
        )).isEqualTo("jsonb");
    }

    @Test
    void shouldRollBackPaymentAggregateAndOutboxEntityTogether() {
        PaymentTransaction payment = payment("PAY-ROLLBACK");

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            paymentAdapter.save(payment);
            outboxAdapter.publishSubmitted(payment.submittedEvent());
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(count("open_finance.payment_transaction", "payment_id", payment.paymentId())).isZero();
        assertThat(count("open_finance.event_outbox", "aggregate_id", payment.paymentId())).isZero();
    }

    /**
     * Insert ordering is the payment adapter's own contract, not a side effect of the outbox flush:
     * with no outbox statement in between, the JDBC idempotency insert must still see the aggregate.
     */
    @Test
    void shouldExposeSavedAggregateToJdbcIdempotencyInsertWithoutOutboxFlush() {
        PaymentTransaction payment = payment("PAY-NO-OUTBOX-FLUSH");
        JdbcPaymentIdempotencyAdapter idempotency = new JdbcPaymentIdempotencyAdapter(jdbc);

        transactions.executeWithoutResult(status -> {
            paymentAdapter.save(payment);
            idempotency.save(binding(payment));
        });

        assertThat(count("open_finance.payment_transaction", "payment_id", payment.paymentId())).isOne();
        assertThat(count("open_finance.payment_idempotency", "payment_id", payment.paymentId())).isOne();
        assertThat(count("open_finance.event_outbox", "aggregate_id", payment.paymentId())).isZero();
    }

    /**
     * The submit order (aggregate, outbox, idempotency) when the stable event id is already in the
     * outbox: the adapter skips its insert and flush, and the transaction still commits once.
     */
    @Test
    void shouldHandleExistsByIdSkipPath() {
        PaymentTransaction payment = payment("PAY-OUTBOX-SKIP");
        transactions.executeWithoutResult(status -> outboxAdapter.publishSubmitted(payment.submittedEvent()));
        JdbcPaymentIdempotencyAdapter idempotency = new JdbcPaymentIdempotencyAdapter(jdbc);

        transactions.executeWithoutResult(status -> {
            paymentAdapter.save(payment);
            outboxAdapter.publishSubmitted(payment.submittedEvent());
            idempotency.save(binding(payment));
        });

        assertThat(count("open_finance.payment_transaction", "payment_id", payment.paymentId())).isOne();
        assertThat(count("open_finance.payment_idempotency", "payment_id", payment.paymentId())).isOne();
        assertThat(count("open_finance.event_outbox", "aggregate_id", payment.paymentId())).isOne();
        assertThat(jdbc.queryForObject(
                "SELECT id FROM open_finance.event_outbox WHERE aggregate_id = ?",
                UUID.class,
                payment.paymentId()
        )).isEqualTo(payment.submittedEvent().eventId());
    }

    @Test
    void shouldRejectOutboxWriteWithoutTheAggregateTransaction() {
        PaymentTransaction payment = payment("PAY-NO-TRANSACTION");

        assertThatThrownBy(() -> outboxAdapter.publishSubmitted(payment.submittedEvent()))
                .isInstanceOf(IllegalTransactionStateException.class);

        assertThat(count("open_finance.payment_transaction", "payment_id", payment.paymentId())).isZero();
        assertThat(count("open_finance.event_outbox", "aggregate_id", payment.paymentId())).isZero();
    }

    @Test
    void shouldClaimInboxEventOnceAndSwallowDuplicate() {
        UUID eventId = UUID.fromString("87396a5c-3acf-41bf-a82c-c5b01a3f7d15");
        AtomicInteger effects = new AtomicInteger();

        assertThat(idempotentMessages.execute(
                eventId.toString(), "payment-worker", effects::incrementAndGet
        )).isTrue();
        assertThat(idempotentMessages.execute(
                eventId.toString(), "payment-worker", effects::incrementAndGet
        )).isFalse();

        assertThat(effects).hasValue(1);
        assertThat(count(
                "open_finance.event_inbox", "event_id::text", eventId.toString()
        )).isOne();
    }

    @Test
    void shouldRollBackInboxClaimWhenBusinessEffectFails() {
        UUID eventId = UUID.fromString("41d0273b-d13a-4bcf-bc7e-f8f539988329");

        assertThatThrownBy(() -> idempotentMessages.execute(
                eventId.toString(), "payment-worker", () -> {
                    throw new IllegalStateException("retryable processing failure");
                }
        )).isInstanceOf(IllegalStateException.class);
        assertThat(count(
                "open_finance.event_inbox", "event_id::text", eventId.toString()
        )).isZero();

        assertThat(idempotentMessages.execute(
                eventId.toString(), "payment-worker", () -> { }
        )).isTrue();
    }

    private int count(String table, String column, String value) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?",
                Integer.class,
                value
        );
    }

    private static IdempotencyRecord binding(PaymentTransaction payment) {
        return new IdempotencyRecord(
                payment.idempotencyKey(),
                payment.tppId(),
                "hash-" + payment.paymentId(),
                PaymentResult.from(payment, "interaction-1"),
                payment.createdAt(),
                payment.createdAt().plus(Duration.ofHours(24))
        );
    }

    private static PaymentTransaction payment(String paymentId) {
        Instant now = Instant.parse("2026-08-02T09:00:00Z");
        PaymentInitiation initiation = new PaymentInitiation(
                "instruction-1",
                "end-to-end-1",
                "debtor-account-1",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Private Person",
                null
        );
        PaymentTransaction generated = PaymentTransaction.create(
                "consent-1",
                "tpp-1",
                "idempotency-" + paymentId,
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                initiation,
                now
        );
        return new PaymentTransaction(
                paymentId,
                generated.consentId(),
                generated.tppId(),
                generated.idempotencyKey(),
                generated.status(),
                generated.debtorAccountId(),
                generated.creditorAccountIdentification(),
                generated.amount(),
                generated.currency(),
                generated.requestedExecutionDate(),
                generated.createdAt(),
                generated.updatedAt()
        );
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = {EventOutboxEntity.class, PaymentTransactionJpaEntity.class})
    @EnableJpaRepositories(basePackageClasses = {
            EventOutboxJpaRepository.class,
            PaymentTransactionJpaRepository.class
    })
    @Import({
            JpaPaymentTransactionAdapter.class,
            TransactionalOutboxPaymentEventAdapter.class,
            JdbcEventInbox.class,
            IdempotentKafkaMessageExecutor.class
    })
    static class TestApplication {

        @Bean
        OutboxEventMetadataProvider outboxEventMetadataProvider() {
            return transaction -> new OutboxEventMetadata(
                    "tenant-a",
                    "corr-123",
                    "cause-456",
                    "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
            );
        }

        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-08-02T10:00:00Z"), ZoneOffset.UTC);
        }
    }
}
