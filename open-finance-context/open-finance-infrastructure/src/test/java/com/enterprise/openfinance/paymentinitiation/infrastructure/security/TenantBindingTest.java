package com.enterprise.openfinance.paymentinitiation.infrastructure.security;

import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PaymentInitiationConfiguration;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PersistenceMode;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PersistenceProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class TenantBindingTest {

    @ParameterizedTest
    @ValueSource(strings = {"tenant-a", "LFI_01", "bank.ae:retail-2", "a"})
    void shouldAcceptTenantIdsThatFitTheOutboxColumnAndCarryNoPii(String tenantId) {
        assertThat(new TenantBinding(tenantId).tenantId()).isEqualTo(tenantId);
    }

    @Test
    void shouldAcceptTheMaximumOutboxColumnLength() {
        String maximum = "t".repeat(120);

        assertThat(new TenantBinding(maximum).tenantId()).isEqualTo(maximum);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ops@bank.ae", "tenant/a", "tenant a", "tenant\nforged", ""})
    void shouldRejectTenantIdsOutsideTheSafePattern(String tenantId) {
        assertThatThrownBy(() -> new TenantBinding(tenantId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("open-finance.tenant.id");
    }

    @Test
    void shouldRejectTenantIdsLongerThanTheOutboxColumn() {
        assertThatThrownBy(() -> new TenantBinding("t".repeat(121)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldAllowAnAbsentOrExactlyMatchingAssertion() {
        TenantBinding binding = new TenantBinding("tenant-a");

        assertThatCode(() -> binding.requireMatches(null)).doesNotThrowAnyException();
        assertThatCode(() -> binding.requireMatches("tenant-a")).doesNotThrowAnyException();
    }

    /** XD-08(6): a present value is accepted only if it equals the binding; nothing is trimmed. */
    @ParameterizedTest
    @ValueSource(strings = {"", "  ", " tenant-a ", "tenant-a ", "TENANT-A", "tenant-evil"})
    void shouldRejectAnyPresentAssertionThatIsNotExactlyTheBindingWithoutEchoingIt(String asserted) {
        TenantBinding binding = new TenantBinding("tenant-a");

        assertThatThrownBy(() -> binding.requireMatches(asserted))
                .isInstanceOf(TenantBindingViolationException.class)
                .hasMessage("Tenant context mismatch");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldDefaultTheSandboxTenantOnlyInMemoryMode(String configured) {
        TenantBinding binding = new PaymentInitiationConfiguration()
                .tenantBinding(properties(configured), mode(PersistenceMode.MEMORY));

        assertThat(binding.tenantId()).isEqualTo("default");
    }

    @ParameterizedTest
    @EnumSource(value = PersistenceMode.class, names = {"JPA", "JDBC"})
    void shouldFailStartupWhenADurableModeHasNoConfiguredTenant(PersistenceMode persistenceMode) {
        assertThatThrownBy(() -> new PaymentInitiationConfiguration()
                .tenantBinding(properties(""), mode(persistenceMode)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPF_TENANT_ID");
        assertThatThrownBy(() -> new PaymentInitiationConfiguration()
                .tenantBinding(properties(null), mode(persistenceMode)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPF_TENANT_ID");
    }

    @ParameterizedTest
    @EnumSource(value = PersistenceMode.class, names = {"JPA", "JDBC"})
    void shouldNeverEmitTheSandboxTenantInADurableMode(PersistenceMode persistenceMode) {
        assertThatThrownBy(() -> new PaymentInitiationConfiguration()
                .tenantBinding(properties("default"), mode(persistenceMode)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPF_TENANT_ID");
    }

    @Test
    void shouldBindTheConfiguredTenantInEveryMode() {
        PaymentInitiationConfiguration configuration = new PaymentInitiationConfiguration();

        assertThat(configuration.tenantBinding(properties(" tenant-it "), mode(PersistenceMode.JPA)).tenantId())
                .isEqualTo("tenant-it");
        assertThat(configuration.tenantBinding(properties("tenant-it"), mode(PersistenceMode.JDBC)).tenantId())
                .isEqualTo("tenant-it");
        assertThat(configuration.tenantBinding(properties("tenant-it"), mode(PersistenceMode.MEMORY)).tenantId())
                .isEqualTo("tenant-it");
        assertThatThrownBy(() -> configuration.tenantBinding(properties("ops@bank.ae"), mode(PersistenceMode.MEMORY)))
                .isInstanceOf(IllegalStateException.class);
    }

    /**
     * The tenant rule reads the same bound mode as every adapter condition, so a durable deployment
     * with a differently cased mode still requires a tenant, and an unknown mode never reaches it.
     */
    @Test
    void shouldBindTheModeCaseInsensitivelyAndRejectUnknownModesNamingTheKey() {
        new ApplicationContextRunner()
                .withUserConfiguration(PaymentInitiationConfiguration.class)
                .withPropertyValues("open-finance.persistence.mode=JPA")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasStackTraceContaining("OPF_TENANT_ID"));
        new ApplicationContextRunner()
                .withUserConfiguration(PaymentInitiationConfiguration.class)
                .withPropertyValues("open-finance.persistence.mode=postgres", "open-finance.tenant.id=tenant-it")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasStackTraceContaining("open-finance.persistence.mode"));
        new ApplicationContextRunner()
                .withUserConfiguration(PaymentInitiationConfiguration.class)
                .withPropertyValues("open-finance.persistence.mode=Memory")
                .run(context -> assertThat(context.getBean(TenantBinding.class).tenantId()).isEqualTo("default"));
    }

    /**
     * A present but empty or blank mode is not the sandbox: with a configured tenant it must fail
     * startup naming the key, not bind the tenant under memory mode (XD-08(5)). TestPropertyValues
     * trims values, so the blank value is added as its own property source.
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void shouldFailStartupNamingTheKeyWhenTheModeIsPresentButBlank(String blank) {
        new ApplicationContextRunner()
                .withUserConfiguration(PaymentInitiationConfiguration.class)
                .withPropertyValues("open-finance.tenant.id=tenant-it")
                .withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new MapPropertySource("blank-mode", Map.of("open-finance.persistence.mode", blank))))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("open-finance.persistence.mode");
                });
    }

    private static PersistenceProperties mode(PersistenceMode mode) {
        return new PersistenceProperties(mode);
    }

    private static TenantBindingProperties properties(String id) {
        TenantBindingProperties properties = new TenantBindingProperties();
        properties.setId(id);
        return properties;
    }
}
