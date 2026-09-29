package com.enterprise.openfinance.paymentinitiation.infrastructure.security;

import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PaymentInitiationConfiguration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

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
                .tenantBinding(properties(configured), "memory");

        assertThat(binding.tenantId()).isEqualTo("default");
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpa", "jdbc"})
    void shouldFailStartupWhenADurableModeHasNoConfiguredTenant(String persistenceMode) {
        assertThatThrownBy(() -> new PaymentInitiationConfiguration()
                .tenantBinding(properties(""), persistenceMode))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPF_TENANT_ID");
        assertThatThrownBy(() -> new PaymentInitiationConfiguration()
                .tenantBinding(properties(null), persistenceMode))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPF_TENANT_ID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpa", "jdbc"})
    void shouldNeverEmitTheSandboxTenantInADurableMode(String persistenceMode) {
        assertThatThrownBy(() -> new PaymentInitiationConfiguration()
                .tenantBinding(properties("default"), persistenceMode))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPF_TENANT_ID");
    }

    @Test
    void shouldBindTheConfiguredTenantInEveryMode() {
        PaymentInitiationConfiguration configuration = new PaymentInitiationConfiguration();

        assertThat(configuration.tenantBinding(properties(" tenant-it "), "jpa").tenantId())
                .isEqualTo("tenant-it");
        assertThat(configuration.tenantBinding(properties("tenant-it"), "jdbc").tenantId())
                .isEqualTo("tenant-it");
        assertThat(configuration.tenantBinding(properties("tenant-it"), "memory").tenantId())
                .isEqualTo("tenant-it");
        assertThatThrownBy(() -> configuration.tenantBinding(properties("ops@bank.ae"), "memory"))
                .isInstanceOf(IllegalStateException.class);
    }

    private static TenantBindingProperties properties(String id) {
        TenantBindingProperties properties = new TenantBindingProperties();
        properties.setId(id);
        return properties;
    }
}
