package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.application.PaymentInitiationService;
import com.enterprise.openfinance.paymentinitiation.domain.command.SubmitPaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentConsent;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentConsentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentSettings;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.model.RiskAssessmentDecision;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PayloadHashPort;
import com.enterprise.openfinance.paymentinitiation.domain.service.PaymentStatusPolicy;
import com.enterprise.openfinance.paymentinitiation.infrastructure.funds.InMemoryFundsReservationAdapter;
import com.enterprise.openfinance.paymentinitiation.support.RequireDockerInCi;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Rolling-upgrade proof for the injective advisory-lock key. A pod on the previous release
 * locks {@code tpp:key}; the current release locks {@link
 * com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope#canonicalKey()}.
 * The two locks do not serialize each other, so PostgreSQL's permanent
 * UNIQUE (tpp_id, idempotency_key) must decide: exactly one payment row, and the losing request
 * fails closed with an idempotency conflict (409) instead of a second payment or a 500, and
 * releases the new hold it created (the legacy writer never used its reservation reference).
 */
@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@Tag("integration")
class IdempotencyLockMixedVersionRaceIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-08-02T10:00:00Z");
    private static final String TPP = "TPP-RACE";
    private static final String KEY = "KEY-RACE";
    private static final String CONSENT = "CONS-RACE";
    private static final String DEBTOR = "ACC-DEBTOR-001";
    private static final String CREDITOR = "AE120001000000123456789";
    private static final String PAYLOAD = "{\"amount\":\"100.00\"}";
    private static final BigDecimal SIMULATOR_BALANCE = new BigDecimal("10000.00");
    private static final PayloadHashPort PAYLOAD_HASH = payload -> Integer.toHexString(payload.hashCode());

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("openfinance")
                    .withUsername("openfinance")
                    .withPassword("openfinance");

    private static JdbcTemplate jdbc;
    private static TransactionTemplate transactions;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/openfinance")
                .load()
                .migrate();
        jdbc = new JdbcTemplate(dataSource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @Test
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void shouldKeepOnePaymentAndFailClosedWhenLegacyAndCanonicalLockHoldersRace() throws Exception {
        JdbcPaymentTransactionAdapter payments = new JdbcPaymentTransactionAdapter(jdbc);
        JdbcPaymentIdempotencyAdapter idempotency = new JdbcPaymentIdempotencyAdapter(jdbc);
        InMemoryFundsReservationAdapter currentReleaseFunds = new InMemoryFundsReservationAdapter();
        PaymentInitiationService currentRelease = currentRelease(payments, idempotency, currentReleaseFunds);
        CountDownLatch legacyInserted = new CountDownLatch(1);
        CountDownLatch legacyMayCommit = new CountDownLatch(1);
        ExecutorService pods = Executors.newFixedThreadPool(2);
        try {
            Future<String> legacyPod = pods.submit(() -> transactions.execute(status -> {
                jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", resultSet -> { }, TPP + ":" + KEY);
                PaymentTransaction legacyPayment = legacyPayment();
                payments.save(legacyPayment);
                legacyInserted.countDown();
                await(legacyMayCommit);
                idempotency.save(new IdempotencyRecord(
                        KEY, TPP, PAYLOAD_HASH.hash(PAYLOAD),
                        PaymentResult.from(legacyPayment, "ix-legacy"),
                        NOW, NOW.plus(Duration.ofHours(24))
                ));
                return legacyPayment.paymentId();
            }));
            assertThat(legacyInserted.await(30, TimeUnit.SECONDS)).isTrue();

            Future<PaymentResult> currentPod = pods.submit(() -> transactions.execute(
                    status -> currentRelease.submitPayment(command())
            ));
            awaitBlockedBackend();
            legacyMayCommit.countDown();

            String legacyPaymentId = legacyPod.get(30, TimeUnit.SECONDS);
            assertThatThrownBy(() -> currentPod.get(30, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOf(IdempotencyConflictException.class)
                    .hasMessage("Idempotency conflict");

            assertThat(paymentIdsForBinding()).containsExactly(legacyPaymentId);
            assertThat(jdbc.queryForObject("""
                    SELECT payment_id FROM open_finance.payment_idempotency
                    WHERE tpp_id = ? AND idempotency_key = ?
                    """, String.class, TPP, KEY)).isEqualTo(legacyPaymentId);
            assertThat(currentReleaseFunds.reserve(DEBTOR, SIMULATOR_BALANCE, "AED", "PROBE-FULL-BALANCE"))
                    .as("the losing request released the new hold it created, so the whole balance is free again")
                    .isEqualTo(FundsReservationOutcome.NEW_HOLD);
        } finally {
            legacyMayCommit.countDown();
            pods.shutdownNow();
        }
    }

    private static PaymentInitiationService currentRelease(
            JdbcPaymentTransactionAdapter payments,
            JdbcPaymentIdempotencyAdapter idempotency,
            InMemoryFundsReservationAdapter funds
    ) {
        PaymentConsent consent = new PaymentConsent(
                CONSENT, PaymentConsentStatus.AUTHORIZED, new BigDecimal("500.00"), "AED",
                PaymentConsent.hashPayee(CREDITOR), Instant.parse("2026-12-31T00:00:00Z")
        );
        return new PaymentInitiationService(
                consentId -> Optional.of(consent).filter(value -> value.consentId().equals(consentId)),
                idempotency,
                payments,
                funds,
                (initiation, tppId) -> RiskAssessmentDecision.PASS,
                (signature, payload) -> true,
                PAYLOAD_HASH,
                event -> { },
                new PaymentStatusPolicy(),
                new PaymentSettings(Duration.ofHours(24)),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static SubmitPaymentCommand command() {
        return new SubmitPaymentCommand(
                TPP, KEY, CONSENT,
                new PaymentInitiation(
                        "INSTR-RACE", "E2E-RACE", DEBTOR, new BigDecimal("100.00"), "AED",
                        "IBAN", CREDITOR, "Vendor LLC", null
                ),
                "ix-current", PAYLOAD, "detached-jws"
        );
    }

    private static PaymentTransaction legacyPayment() {
        return new PaymentTransaction(
                "PAY-LEGACY-RACE", CONSENT, TPP, KEY, PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                DEBTOR, CREDITOR, new BigDecimal("100.00"), "AED", null, NOW, NOW
        );
    }

    /** Waits until the current-release request is blocked behind the uncommitted legacy row. */
    private static void awaitBlockedBackend() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            Integer blocked = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """, Integer.class);
            if (blocked != null && blocked > 0) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("The current-release request never reached the database lock wait");
    }

    private static List<String> paymentIdsForBinding() {
        return jdbc.queryForList("""
                SELECT payment_id FROM open_finance.payment_transaction
                WHERE tpp_id = ? AND idempotency_key = ?
                """, String.class, TPP, KEY);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for the race to line up");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
