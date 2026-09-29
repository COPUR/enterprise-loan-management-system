package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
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
import org.springframework.boot.persistence.autoconfigure.PersistenceExceptionTranslationAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PostgreSQL proof that the (tpp_id, idempotency_key) binding is permanent: an expired
 * retention floor neither hides nor rebinds it, and a second payment row for the same key is
 * reported as an idempotency conflict instead of an unexpected integrity error. The adapters are
 * the Spring beans, behind the same repository exception translation as the provider, so a
 * conflict must survive that translation as the typed 409 exception.
 */
@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@Tag("integration")
@SpringBootTest(
        classes = PaymentIdempotencyBindingIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "open-finance.persistence.mode=jpa",
                "spring.flyway.locations=classpath:db/migration/openfinance",
                "spring.jpa.hibernate.ddl-auto=validate",
                "spring.jpa.open-in-view=false"
        }
)
class PaymentIdempotencyBindingIntegrationTest {

    private static final Instant CREATED_AT = Instant.parse("2026-08-01T09:00:00Z");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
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
    private PaymentTransactionPort jpaPayments;

    @Autowired
    private PaymentIdempotencyPort idempotency;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldKeepExpiredBindingAndRefuseToRebindIt() {
        JdbcPaymentTransactionAdapter payments = new JdbcPaymentTransactionAdapter(jdbc);
        PaymentTransaction original = payment("PAY-BIND-1", "KEY-EXPIRED");
        IdempotencyRecord binding = binding(original, "HASH-ORIGINAL", CREATED_AT);
        transactions.executeWithoutResult(status -> {
            payments.save(original);
            idempotency.save(binding);
        });
        Instant afterRetentionFloor = binding.expiresAt().plus(Duration.ofHours(1));

        Optional<IdempotencyRecord> found = idempotency.find("KEY-EXPIRED", "TPP-1", afterRetentionFloor);

        assertThat(found).contains(binding);

        PaymentTransaction second = payment("PAY-BIND-2", "KEY-OTHER");
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            payments.save(second);
            idempotency.save(new IdempotencyRecord(
                    "KEY-EXPIRED", "TPP-1", "HASH-CHANGED",
                    PaymentResult.from(second, "ix-2"),
                    afterRetentionFloor,
                    afterRetentionFloor.plus(Duration.ofHours(24))
            ));
        }))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");

        assertThat(jdbc.queryForMap("""
                SELECT payment_id, request_hash FROM open_finance.payment_idempotency
                WHERE idempotency_key = 'KEY-EXPIRED' AND tpp_id = 'TPP-1'
                """))
                .containsEntry("payment_id", "PAY-BIND-1")
                .containsEntry("request_hash", "HASH-ORIGINAL");
        assertThat(paymentRows("PAY-BIND-2")).isZero();
    }

    @Test
    void shouldReportSecondJpaPaymentForTheSameKeyAsIdempotencyConflict() {
        transactions.executeWithoutResult(status -> jpaPayments.save(payment("PAY-JPA-1", "KEY-JPA")));

        assertThatThrownBy(() -> transactions.executeWithoutResult(
                status -> jpaPayments.save(payment("PAY-JPA-2", "KEY-JPA"))
        ))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");

        assertThat(paymentRows("PAY-JPA-1")).isOne();
        assertThat(paymentRows("PAY-JPA-2")).isZero();
    }

    @Test
    void shouldReportSecondJdbcPaymentForTheSameKeyAsIdempotencyConflict() {
        JdbcPaymentTransactionAdapter jdbcPayments = new JdbcPaymentTransactionAdapter(jdbc);
        transactions.executeWithoutResult(status -> jdbcPayments.save(payment("PAY-JDBC-1", "KEY-JDBC")));

        assertThatThrownBy(() -> transactions.executeWithoutResult(
                status -> jdbcPayments.save(payment("PAY-JDBC-2", "KEY-JDBC"))
        ))
                .isInstanceOf(IdempotencyConflictException.class)
                .hasMessage("Idempotency conflict");

        assertThat(paymentRows("PAY-JDBC-1")).isOne();
        assertThat(paymentRows("PAY-JDBC-2")).isZero();
    }

    private int paymentRows(String paymentId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM open_finance.payment_transaction WHERE payment_id = ?",
                Integer.class,
                paymentId
        );
    }

    private static IdempotencyRecord binding(PaymentTransaction payment, String requestHash, Instant createdAt) {
        return new IdempotencyRecord(
                payment.idempotencyKey(), payment.tppId(), requestHash,
                PaymentResult.from(payment, "ix-1"),
                createdAt,
                createdAt.plus(Duration.ofHours(24))
        );
    }

    private static PaymentTransaction payment(String paymentId, String idempotencyKey) {
        return new PaymentTransaction(
                paymentId, "CONSENT-1", "TPP-1", idempotencyKey,
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                "DEBTOR-1", "AE120001000000123456789", new BigDecimal("100.00"), "AED",
                null, CREATED_AT, CREATED_AT
        );
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            FlywayAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            PersistenceExceptionTranslationAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = PaymentTransactionJpaEntity.class)
    @EnableJpaRepositories(basePackageClasses = PaymentTransactionJpaRepository.class)
    @Import({JpaPaymentTransactionAdapter.class, JdbcPaymentIdempotencyAdapter.class})
    static class TestApplication {
    }
}
