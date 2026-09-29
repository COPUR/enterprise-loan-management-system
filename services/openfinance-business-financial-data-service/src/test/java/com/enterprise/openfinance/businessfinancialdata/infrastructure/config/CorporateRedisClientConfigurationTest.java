package com.enterprise.openfinance.businessfinancialdata.infrastructure.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An inconsistent pair of Redis budgets must stop startup: otherwise the connection budget silently bounds the
 * handshake by the command budget or shadows the connect timeout (HLD 15.3, 20). No Redis is contacted.
 */
@Tag("unit")
class CorporateRedisClientConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DataRedisAutoConfiguration.class))
            .withUserConfiguration(CorporateRedisClientConfiguration.class);

    @Test
    void shouldStartWithTheSeparatedConnectionAndCommandBudgets() {
        contextRunner
                .withPropertyValues(
                        "spring.data.redis.timeout=1s",
                        "spring.data.redis.connect-timeout=500ms",
                        "openfinance.businessfinancialdata.cache.command-timeout=100ms")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(LettuceConnectionFactory.class));
    }

    @Test
    void shouldRefuseAConnectionBudgetThatShadowsTheConnectTimeout() {
        // The E-04(a) values: a 100 ms connection budget ended every handshake long before the 500 ms connect timeout.
        contextRunner
                .withPropertyValues(
                        "spring.data.redis.timeout=100ms",
                        "spring.data.redis.connect-timeout=500ms",
                        "openfinance.businessfinancialdata.cache.command-timeout=100ms")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("must not be shorter than spring.data.redis.connect-timeout"));
    }

    @Test
    void shouldRefuseACommandBudgetAboveTheConnectionBudget() {
        contextRunner
                .withPropertyValues(
                        "spring.data.redis.timeout=1s",
                        "spring.data.redis.connect-timeout=500ms",
                        "openfinance.businessfinancialdata.cache.command-timeout=2s")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("must not be shorter than openfinance.businessfinancialdata.cache.command-timeout"));
    }

    @Test
    void shouldRefuseAnUnboundedCommandBudget() {
        contextRunner
                .withPropertyValues("openfinance.businessfinancialdata.cache.command-timeout=0ms")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("command-timeout must be a positive duration"));
    }
}
