package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import jakarta.validation.constraints.AssertFalse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The tenant this deployment serves (XD-08). It is explicit event context (outbox HLD section 3, principle 5)
 * and is taken from configuration only: a request {@code X-Tenant-ID} is accepted solely when it equals this
 * value. The pattern keeps personal data such as e-mail addresses out of the {@code tenantId} Kafka header, and
 * the reserved value {@code default} is refused so it is never emitted.
 *
 * @param tenantId deployment tenant identifier ({@code OPENFINANCE_CA_TENANT_ID})
 */
@Validated
@ConfigurationProperties(prefix = "openfinance.tenancy")
public record TenancyProperties(
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,120}$") String tenantId
) {

    @AssertFalse(message = "the reserved tenant 'default' is not a deployment tenant")
    public boolean isReservedDefaultTenant() {
        return "default".equalsIgnoreCase(tenantId);
    }
}
