package com.enterprise.openfinance.paymentinitiation;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentInitiationUseCase;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentConsentPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.TransactionalOutboxPaymentEventAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.InMemoryPaymentConsentAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JpaPaymentTransactionAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBinding;
import com.enterprise.openfinance.paymentinitiation.support.RequireDockerInCi;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@Tag("integration")
@SpringBootTest(
        classes = OpenFinanceProviderApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.profiles.active=open-finance-provider",
                "open-finance.cache.idempotency-enabled=false",
                "open-finance.tenant.id=tenant-it",
                "open-finance.funds.reservation.mode=unavailable",
                "open-finance.kafka.payment-execution.enabled=false",
                "management.opentelemetry.tracing.export.otlp.enabled=false",
                "management.otlp.metrics.export.enabled=false"
        }
)
class OpenFinanceProviderApplicationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("openfinance")
            .withUsername("openfinance")
            .withPassword("openfinance-test");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private PaymentInitiationUseCase paymentInitiationUseCase;

    @Autowired
    private PaymentTransactionPort paymentTransactionPort;

    @Autowired
    private PaymentIdempotencyPort paymentIdempotencyPort;

    @Autowired
    private PaymentEventPort paymentEventPort;

    @Autowired
    private FundsReservationPort fundsReservationPort;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TenantBinding tenantBinding;

    @Autowired
    private PaymentConsentPort paymentConsentPort;

    @Test
    void shouldBootTheDeployableProviderWithDurableAdaptersMigrationsAndTheKnownConsentGap() {
        assertThat(paymentInitiationUseCase).isNotNull();
        assertThat(paymentConsentPort)
                .as("known gap (DDD-05): payment consent validation still uses the seeded fixture adapter, "
                        + "so payment initiation is not production-ready until the Consent Authorization ACL "
                        + "story replaces it; this assertion must change with that story")
                .isInstanceOf(InMemoryPaymentConsentAdapter.class);
        assertThat(paymentTransactionPort).isInstanceOf(JpaPaymentTransactionAdapter.class);
        assertThat(paymentIdempotencyPort).isInstanceOf(JdbcPaymentIdempotencyAdapter.class);
        assertThat(paymentEventPort).isInstanceOf(TransactionalOutboxPaymentEventAdapter.class);
        assertThat(tenantBinding.tenantId())
                .as("durable modes stamp events with the configured tenant, never 'default'")
                .isEqualTo("tenant-it");
        assertThatThrownBy(() -> fundsReservationPort.reserve("ACC-DEBTOR-001", BigDecimal.ONE, "AED", "BOOT-PROBE"))
                .as("the durable profile never falls back to the seeded in-memory balances")
                .isInstanceOf(FundsReservationUnavailableException.class);

        Integer migratedTables = jdbc.queryForObject("""
                SELECT count(*)
                FROM information_schema.tables
                WHERE table_schema = 'open_finance'
                  AND table_name IN ('payment_transaction', 'event_outbox', 'event_inbox')
                """, Integer.class);
        assertThat(migratedTables).isEqualTo(3);
    }
}
