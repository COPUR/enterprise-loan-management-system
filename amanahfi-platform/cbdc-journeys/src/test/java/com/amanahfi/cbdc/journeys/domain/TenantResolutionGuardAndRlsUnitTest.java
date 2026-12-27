package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.infrastructure.persistence.TenantRlsSessionContext;
import com.amanahfi.cbdc.journeys.infrastructure.security.TenantResolutionGuard;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

class TenantResolutionGuardAndRlsUnitTest {

    @Test
    void resolvesSignedTenantClaimVerifiesMembershipRejects403AndClearsInFinally() {
        UUID tenant = UUID.randomUUID();
        assertThat(TenantResolutionGuard.resolveTenant(
                Map.of("tenant_id", tenant.toString()), null, "kc", "sub-1", null))
                .isEqualTo(tenant);

        assertThat(TenantResolutionGuard.resolveTenant(
                Map.of(), tenant.toString(), "kc", "sub-1", (k, t) -> k.equals("kc:sub-1") && t.equals(tenant)))
                .isEqualTo(tenant);

        assertThatThrownBy(() -> TenantResolutionGuard.resolveTenant(
                Map.of(), tenant.toString(), "kc", "sub-1", (k, t) -> false))
                .isInstanceOf(TenantResolutionGuard.TenantAccessDeniedException.class)
                .extracting(e -> ((TenantResolutionGuard.TenantAccessDeniedException) e).status())
                .isEqualTo(403);

        assertThatThrownBy(() -> TenantResolutionGuard.resolveTenant(
                Map.of(), "not-a-uuid", "kc", "sub-1", (k, t) -> true))
                .isInstanceOf(TenantResolutionGuard.TenantAccessDeniedException.class);

        assertThatThrownBy(() -> TenantResolutionGuard.resolveTenant(
                Map.of(), null, "kc", "sub-1", (k, t) -> true))
                .isInstanceOf(TenantResolutionGuard.TenantAccessDeniedException.class);

        TenantResolutionGuard.runWithTenant(tenant, () ->
                assertThat(TenantResolutionGuard.currentTenant()).contains(tenant));
        assertThat(TenantResolutionGuard.currentTenant()).isEmpty();
    }

    @Test
    void tenantRlsSessionContextCallsSetConfigAndComplianceAudit() {
        JdbcTemplate jdbc = Mockito.mock(JdbcTemplate.class);
        TenantRlsSessionContext ctx = new TenantRlsSessionContext(jdbc);
        UUID tenant = UUID.randomUUID();
        ctx.applyTenant(tenant);
        verify(jdbc).queryForObject("SELECT set_config('app.current_tenant', ?, true)", String.class, tenant.toString());

        ctx.recordComplianceAudit(tenant, "mem-1", "sub-1", "TRANSFER", "tx-1", "ALLOWED");
        verify(jdbc).update(
                any(String.class),
                eq(tenant.toString()), any(String.class), eq("mem-1"), eq("sub-1"), eq("TRANSFER"), eq("tx-1"), eq("ALLOWED"));
    }
}
