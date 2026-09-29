package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.MdcOutboxEventMetadataProvider;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.NoOpPaymentEventAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.OutboxEventMetadataProvider;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.TransactionalOutboxPaymentEventAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.IdempotentKafkaMessageExecutor;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.JdbcDltAuditTrail;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.JdbcEventInbox;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.PaymentExecutionCommandListener;
import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.PaymentExecutionDltAuditListener;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxJpaRepository;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentTransactionAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBinding;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * HLD § 24 steps 2-3 deploy the JDBC adapters behind open-finance.persistence.mode=jdbc, and HLD
 * § 13 requires every consumer to claim a durable inbox. Both durable modes must therefore wire the
 * outbox, inbox and DLT audit, and a consumer without them must fail with an explicit message.
 */
@Tag("unit")
class DurablePersistenceModeWiringTest {

    private final ApplicationContextRunner adapters = new ApplicationContextRunner()
            .withBean(EventOutboxJpaRepository.class, () -> mock(EventOutboxJpaRepository.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(Tracer.class, () -> Tracer.NOOP)
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(TenantBinding.class, () -> new TenantBinding("tenant-it"))
            .withUserConfiguration(
                    NoOpPaymentEventAdapter.class,
                    TransactionalOutboxPaymentEventAdapter.class,
                    MdcOutboxEventMetadataProvider.class,
                    JdbcEventInbox.class,
                    IdempotentKafkaMessageExecutor.class,
                    JdbcDltAuditTrail.class,
                    JdbcPaymentTransactionAdapter.class,
                    JdbcPaymentIdempotencyAdapter.class
            );

    @Test
    void jdbcModeWiresOutboxInboxAndDltAudit() {
        adapters.withPropertyValues("open-finance.persistence.mode=jdbc").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PaymentEventPort.class);
            assertThat(context.getBean(PaymentEventPort.class))
                    .as("jdbc mode must write the outbox in the aggregate transaction, not drop the fact")
                    .isInstanceOf(TransactionalOutboxPaymentEventAdapter.class);
            assertThat(context).hasSingleBean(OutboxEventMetadataProvider.class);
            assertThat(context).hasSingleBean(JdbcEventInbox.class);
            assertThat(context).hasSingleBean(IdempotentKafkaMessageExecutor.class);
            assertThat(context).hasSingleBean(JdbcDltAuditTrail.class);
            assertThat(context.getBean(PaymentTransactionPort.class))
                    .isInstanceOf(JdbcPaymentTransactionAdapter.class);
            assertThat(context.getBean(PaymentIdempotencyPort.class))
                    .isInstanceOf(JdbcPaymentIdempotencyAdapter.class);
        });
    }

    @Test
    void memoryModeKeepsNoOpPublisherAndNoInbox() {
        adapters.withPropertyValues("open-finance.persistence.mode=memory").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PaymentEventPort.class);
            assertThat(context.getBean(PaymentEventPort.class)).isInstanceOf(NoOpPaymentEventAdapter.class);
            assertThat(context).doesNotHaveBean(OutboxEventMetadataProvider.class);
            assertThat(context).doesNotHaveBean(JdbcEventInbox.class);
            assertThat(context).doesNotHaveBean(IdempotentKafkaMessageExecutor.class);
            assertThat(context).doesNotHaveBean(JdbcDltAuditTrail.class);
        });
    }

    /**
     * One parser for open-finance.persistence.mode: an unknown value fails startup naming the key,
     * instead of wiring neither the memory nor the durable adapters.
     */
    @Test
    void unknownModeFailsStartupNamingTheKey() {
        adapters.withPropertyValues("open-finance.persistence.mode=postgres").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasStackTraceContaining("open-finance.persistence.mode");
        });
    }

    /**
     * Only an absent property means the sandbox. A present but empty or blank value (an empty Helm
     * extraEnv override of the profile's mode: jpa) must fail startup naming the key, never wire the
     * sandbox tenant, the no-op publisher and in-memory payments (XD-08(5), XD-12, UAE-C18).
     * TestPropertyValues trims values, so the blank value is added as its own property source.
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void blankModeFailsStartupNamingTheKey(String blank) {
        adapters.withInitializer(propertySource(new MapPropertySource(
                        "blank-mode", Map.of("open-finance.persistence.mode", blank))))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("open-finance.persistence.mode");
                });
    }

    /** The same through the environment variable that overrides the provider profile. */
    @Test
    void emptyModeEnvironmentVariableFailsStartupNamingTheKey() {
        adapters.withInitializer(propertySource(new SystemEnvironmentPropertySource(
                        "test-systemEnvironment", Map.of("OPEN_FINANCE_PERSISTENCE_MODE", ""))))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("open-finance.persistence.mode");
                });
    }

    @Test
    void absentModeKeepsTheSandboxDefault() {
        adapters.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PaymentEventPort.class)).isInstanceOf(NoOpPaymentEventAdapter.class);
            assertThat(context).doesNotHaveBean(JdbcEventInbox.class);
        });
    }

    /**
     * Enum binding is case-insensitive, so every condition must agree: JDBC wires the whole durable
     * set, not the JDBC aggregate adapter without the outbox, inbox and DLT audit.
     */
    @Test
    void upperCaseModeWiresTheSameDurableAdaptersAsLowerCase() {
        adapters.withPropertyValues("open-finance.persistence.mode=JDBC").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PaymentEventPort.class);
            assertThat(context.getBean(PaymentEventPort.class))
                    .isInstanceOf(TransactionalOutboxPaymentEventAdapter.class);
            assertThat(context).hasSingleBean(JdbcEventInbox.class);
            assertThat(context).hasSingleBean(IdempotentKafkaMessageExecutor.class);
            assertThat(context).hasSingleBean(JdbcDltAuditTrail.class);
            assertThat(context.getBean(PaymentTransactionPort.class))
                    .isInstanceOf(JdbcPaymentTransactionAdapter.class);
            assertThat(context.getBean(PaymentIdempotencyPort.class))
                    .isInstanceOf(JdbcPaymentIdempotencyAdapter.class);
        });
    }

    @Test
    void consumerEnabledInMemoryModeFailsFastWithExplicitMessage() {
        List<String> registeredListeners = new CopyOnWriteArrayList<>();
        BeanFactoryPostProcessor listenerProbe = beanFactory -> {
            registeredListeners.addAll(List.of(beanFactory.getBeanNamesForType(
                    PaymentExecutionCommandListener.class, false, false)));
            registeredListeners.addAll(List.of(beanFactory.getBeanNamesForType(
                    PaymentExecutionDltAuditListener.class, false, false)));
        };

        new ApplicationContextRunner()
                .withPropertyValues(
                        "open-finance.persistence.mode=memory",
                        "open-finance.kafka.payment-execution.enabled=true"
                )
                .withBean(BeanFactoryPostProcessor.class, () -> listenerProbe)
                .withBean(PaymentExecutionUseCase.class, () -> mock(PaymentExecutionUseCase.class))
                .withBean(OpenFinanceEventingMetrics.class,
                        () -> new OpenFinanceEventingMetrics(new SimpleMeterRegistry(), Clock.systemUTC()))
                .withUserConfiguration(
                        PaymentExecutionCommandListener.class,
                        PaymentExecutionDltAuditListener.class,
                        JdbcEventInbox.class,
                        IdempotentKafkaMessageExecutor.class,
                        JdbcDltAuditTrail.class,
                        PaymentExecutionKafkaConfiguration.class
                )
                .run(context -> {
                    assertThat(registeredListeners)
                            .as("the listeners are registered, so the guard, not their absence, stops startup")
                            .hasSize(2);
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("requires open-finance.persistence.mode");
                });
    }

    private static ApplicationContextInitializer<ConfigurableApplicationContext> propertySource(
            PropertySource<?> source
    ) {
        return context -> context.getEnvironment().getPropertySources().addFirst(source);
    }
}
